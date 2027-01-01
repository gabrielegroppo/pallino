package httpapi_test

import (
	"context"
	"io"
	"io/fs"
	"log/slog"
	"net/http/httptest"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/httpapi"
	"github.com/GabrieleGroppo/pallino/cloud/internal/postgres"
	"github.com/GabrieleGroppo/pallino/cloud/migrations"
)

// Who made a note or a task (migration 019), and who can take it to another space: whoever made it, and the owner of the
// space it is in, who can take anything. docs/API.md, "Chi può fare che cosa".

// taken is a task or a note as the server answered it, written again later in another space.
func takenTask(t taskWire, to string) taskWire {
	t.Space, t.Base, t.At = to, t.Revision, time.Now().UTC()
	t.Revision, t.UpdatedBy, t.CreatedBy = 0, nil, nil
	return t
}

func takenNote(n noteWire, to string) noteWire {
	n.Space, n.Base, n.At, n.Text = to, n.Revision, time.Now().UTC(), nil
	n.Revision, n.TextRevision, n.UpdatedBy, n.CreatedBy = 0, 0, nil, nil
	return n
}

func wantMaker(t *testing.T, what string, got *string, want string) {
	t.Helper()
	if (got == nil) != (want == "") || (got != nil && *got != want) {
		t.Fatalf("%s: made by %v, want %q", what, got, want)
	}
}

// A member takes to another space what they made, and nothing else; the owner takes anything.
//
// A shared space with a note and a task of the owner's and of the member's.
//   - Each says who made it, and goes on saying it when somebody else changes it.
//   - The member takes the owner's away: "settled" with the record as it is, in its space. No head moves, nothing is deleted
//     for the owner, and the member's own space stays empty. Asking with if_unchanged from the current state is the same.
//   - The member takes theirs: they are in the other space, still theirs, and gone for the owner.
//   - The owner takes the member's note and task: they go, and a member who isn't there is no maker.
func TestOnlyTheMakerOrTheOwnerMovesARecord(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("owner", "member")
	owner, member := tokens[0], tokens[1]
	ownerM, memberM := f.membershipOf(owner, space), f.membershipOf(member, space)
	ownerHome, memberHome := f.space(owner, "Home").ID, f.space(member, "Mine").ID

	theirs := f.round(owner, roundWire{Notes: []noteWire{aNote(space, "The owner's", "a")}, Tasks: []taskWire{aTask(space, "The owner's")}}).Outcomes
	ownerNote, ownerTask := *theirs[0].Note, *theirs[1].Task
	wantMaker(t, "the owner's note", ownerNote.CreatedBy, ownerM)
	wantMaker(t, "the owner's task", ownerTask.CreatedBy, ownerM)

	edited := takenTask(ownerTask, space)
	edited.Data = object(map[string]any{"schema": 1, "title": "Changed by the member", "done": false})
	changed := f.round(member, roundWire{Tasks: []taskWire{edited}}).Outcomes[0].Task
	wantMaker(t, "changed by the member", changed.CreatedBy, ownerM)
	if changed.UpdatedBy == nil || *changed.UpdatedBy != memberM {
		t.Fatalf("who changed it: %+v", changed)
	}
	ownerTask = *changed

	head := f.head(owner)
	for _, asks := range []bool{false, true} {
		note, task := takenNote(ownerNote, memberHome), takenTask(ownerTask, memberHome)
		note.If, task.If = asks, asks
		a := f.round(member, roundWire{Notes: []noteWire{note}, Tasks: []taskWire{task}})
		if o := a.Outcomes[0]; o.Code != "settled" || o.Note == nil || o.Note.Space != space || o.Note.Revision != ownerNote.Revision {
			t.Fatalf("the owner's note taken away (asks: %v): %+v %+v", asks, o, o.Note)
		}
		if o := a.Outcomes[1]; o.Code != "settled" || o.Task == nil || o.Task.Space != space || o.Task.Revision != ownerTask.Revision {
			t.Fatalf("the owner's task taken away (asks: %v): %+v %+v", asks, o, o.Task)
		}
	}
	if got := f.head(owner); got != head {
		t.Fatalf("a move that was refused moved a head: %d, was %d", got, head)
	}
	if got := f.pull(owner, 1).Deleted; len(got) != 0 {
		t.Fatalf("the owner lost %+v", got)
	}

	own := f.round(member, roundWire{Notes: []noteWire{aNote(space, "The member's", "b")}, Tasks: []taskWire{aTask(space, "The member's")}}).Outcomes
	wantMaker(t, "the member's note", own[0].Note.CreatedBy, memberM)
	moved := f.round(member, roundWire{Notes: []noteWire{takenNote(*own[0].Note, memberHome)}, Tasks: []taskWire{takenTask(*own[1].Task, memberHome)}}).Outcomes
	home := f.membershipOf(member, memberHome)
	if moved[0].Note == nil || moved[0].Note.Space != memberHome || moved[1].Task == nil || moved[1].Task.Space != memberHome {
		t.Fatalf("the member's own: %+v %+v", moved[0].Note, moved[1].Task)
	}
	wantMaker(t, "the member's note, moved", moved[0].Note.CreatedBy, home)
	wantMaker(t, "the member's task, moved", moved[1].Task.CreatedBy, home)
	if got := f.pull(owner, head).Deleted; len(got) != 2 {
		t.Fatalf("what left the shared space, for the owner: %+v", got)
	}

	more := f.round(member, roundWire{Notes: []noteWire{aNote(space, "Another", "c")}, Tasks: []taskWire{aTask(space, "Another")}}).Outcomes
	byOwner := f.round(owner, roundWire{Notes: []noteWire{takenNote(*more[0].Note, ownerHome)}, Tasks: []taskWire{takenTask(*more[1].Task, ownerHome)}}).Outcomes
	if byOwner[0].Note == nil || byOwner[0].Note.Space != ownerHome || byOwner[1].Task == nil || byOwner[1].Task.Space != ownerHome {
		t.Fatalf("the owner takes the member's: %+v %+v", byOwner[0].Note, byOwner[1].Task)
	}
	wantMaker(t, "in a space its maker isn't in", byOwner[0].Note.CreatedBy, "")
}

// What goes with a move, and what stays.
//
//   - A member takes their task, sending along the owner's subtask as a client from before does: the subtask stays, as a task
//     of its own. The same with a note of theirs and the owner's task linked to it.
//   - A text written in the same request as a note's refused move is kept: only the move is lost.
//   - A project, even one the member made, doesn't leave the space: what others put in it would go too. The owner takes it,
//     with everything in it, and what the member made is still theirs there.
func TestAMemberMovesNobodyElsesAlong(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("owner", "member")
	owner, member := tokens[0], tokens[1]
	memberHome := f.space(member, "Mine").ID
	made := f.round(member, roundWire{Projects: []projectWire{{ID: newUUID(), Space: space, Name: "Trip", At: past(time.Minute)}},
		Notes: []noteWire{aNote(space, "The member's", "a")}, Tasks: []taskWire{aTask(space, "The member's")}}).Outcomes
	project, note, parent := *made[0].Project, *made[1].Note, *made[2].Task
	sub, linked := aTask(space, "A subtask of the owner's"), aTask(space, "The owner's, in the note")
	sub.Parent, linked.Note = ref(parent.ID), ref(note.ID)
	inProject := aNote(space, "The owner's", "b")
	inProject.Project = ref(project.ID)
	theirs := f.round(owner, roundWire{Notes: []noteWire{inProject}, Tasks: []taskWire{sub, linked}}).Outcomes

	movedSub, movedLinked := takenTask(*theirs[1].Task, memberHome), takenTask(*theirs[2].Task, memberHome)
	a := f.round(member, roundWire{Notes: []noteWire{takenNote(note, memberHome)}, Tasks: []taskWire{takenTask(parent, memberHome), movedSub, movedLinked}}).Outcomes
	if a[0].Note.Space != memberHome || a[1].Task.Space != memberHome {
		t.Fatalf("the member's own: %+v %+v", a[0].Note, a[1].Task)
	}
	if got := a[2].Task; got == nil || got.Space != space || got.Parent != nil {
		t.Fatalf("the owner's subtask: %+v", got)
	}
	if got := a[3].Task; got == nil || got.Space != space || got.Note != nil {
		t.Fatalf("the owner's task linked to the note: %+v", got)
	}

	written := *theirs[0].Note
	away := takenNote(written, memberHome)
	away.Project = nil
	away.Text = &noteTextWire{Title: "The owner's", Body: "b, and the member's line", UpdatedAt: time.Now().UTC(), Base: written.TextRevision, Blobs: []blobRefWire{}}
	if o := f.round(member, roundWire{Notes: []noteWire{away}}).Outcomes[0]; o.Code != "settled" || o.Note.Space != space || o.Note.Project == nil || o.Note.TextRevision <= written.TextRevision {
		t.Fatalf("a text with a refused move: %+v %+v", o, o.Note)
	}

	take := projectWire{ID: project.ID, Space: memberHome, Name: "Trip", At: time.Now().UTC(), Base: project.Revision}
	if o := f.round(member, roundWire{Projects: []projectWire{take}}).Outcomes[0]; o.Code != "settled" || o.Project == nil || o.Project.Space != space || o.Project.Revision != project.Revision {
		t.Fatalf("the member takes a project: %+v %+v", o, o.Project)
	}
	mine := aTask(space, "The member's, in the project")
	mine.Project = ref(project.ID)
	f.round(member, roundWire{Tasks: []taskWire{mine}})
	other := f.space(owner, "Both")
	f.join(member, f.invite(owner, other.ID), "member")
	take.Space = other.ID
	if o := f.round(owner, roundWire{Projects: []projectWire{take}}).Outcomes[0]; o.Project == nil || o.Project.Space != other.ID {
		t.Fatalf("the owner takes a project: %+v", o)
	}
	for _, k := range f.pull(member, 1).Tasks {
		if k.ID == mine.ID {
			if k.Space != other.ID {
				t.Fatalf("what was in the project: %+v", k)
			}
			wantMaker(t, "moved with the project", k.CreatedBy, f.membershipOf(member, other.ID))
			return
		}
	}
	t.Fatal("the member's task didn't come with the project")
}

// Deleting and putting back what somebody else made doesn't make it one's own.
//
//   - The member deletes the owner's note and task and sends them again: they are back, the owner's, and don't leave.
//   - The owner deletes the member's task and puts it back: it is still the member's, who can take it.
func TestAMakerIsKeptThroughADeletion(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("owner", "member")
	owner, member := tokens[0], tokens[1]
	ownerM, memberM := f.membershipOf(owner, space), f.membershipOf(member, space)
	memberHome := f.space(member, "Mine").ID
	note, task, mine := aNote(space, "The owner's", "a"), aTask(space, "The owner's"), aTask(space, "The member's")
	first := f.round(owner, roundWire{Notes: []noteWire{note}, Tasks: []taskWire{task}}).Outcomes
	own := f.round(member, roundWire{Tasks: []taskWire{mine}}).Outcomes[0].Task

	gone := f.round(member, roundWire{Deleted: []goneWire{{Kind: "note", ID: note.ID, At: time.Now().UTC(), Base: first[0].Note.Revision}, {Kind: "task", ID: task.ID, At: time.Now().UTC(), Base: first[1].Task.Revision}}}).Outcomes
	note.Base, note.At, task.Base, task.At = gone[0].Deleted.Revision, time.Now().UTC(), gone[1].Deleted.Revision, time.Now().UTC()
	back := f.round(member, roundWire{Notes: []noteWire{note}, Tasks: []taskWire{task}}).Outcomes
	if back[0].Note == nil || back[1].Task == nil {
		t.Fatalf("put back: %+v", back)
	}
	wantMaker(t, "a note put back", back[0].Note.CreatedBy, ownerM)
	wantMaker(t, "a task put back", back[1].Task.CreatedBy, ownerM)
	if o := f.round(member, roundWire{Tasks: []taskWire{takenTask(*back[1].Task, memberHome)}}).Outcomes[0]; o.Task == nil || o.Task.Space != space {
		t.Fatalf("taken away after putting it back: %+v", o.Task)
	}

	d := f.round(owner, roundWire{Deleted: []goneWire{{Kind: "task", ID: mine.ID, At: time.Now().UTC(), Base: own.Revision}}}).Outcomes[0].Deleted
	mine.Base, mine.At = d.Revision, time.Now().UTC()
	again := f.round(owner, roundWire{Tasks: []taskWire{mine}}).Outcomes[0].Task
	wantMaker(t, "the member's, put back by the owner", again.CreatedBy, memberM)
	if o := f.round(member, roundWire{Tasks: []taskWire{takenTask(*again, memberHome)}}).Outcomes[0]; o.Task == nil || o.Task.Space != memberHome {
		t.Fatalf("the member takes theirs: %+v", o.Task)
	}
}

// Migration 019 says who made what only where it is known.
//
// A database at 018 with the owner's space, and one shared with a member, each with a note, a task and a deleted task.
//   - In the space with nobody else they are the owner's.
//   - In the shared one their maker isn't known: created_by is null, the member can't take them away, the owner can.
func TestMigrationToCreators(t *testing.T) {
	store := unmigratedStore(t)
	ctx := context.Background()
	names, err := fs.Glob(migrations.Files, "*.sql")
	if err != nil {
		t.Fatal(err)
	}
	var before []string
	for _, name := range names {
		if name < "019" {
			before = append(before, name)
		}
	}
	applyMigrations(t, store, before...)
	id := func(query string, args ...any) (out string) {
		t.Helper()
		if err := store.DB.QueryRow(query, args...).Scan(&out); err != nil {
			t.Fatalf("%s: %v", query, err)
		}
		return out
	}
	user := func(name string) string {
		return id(`INSERT INTO users(email,first_name,last_name,password_hash,username,revision) VALUES($1||'@example.com','A','B','x',$1,9) RETURNING id::text`, name)
	}
	owner, member := user("alice"), user("bruno")
	space := func(owner, name string) string {
		s := id(`INSERT INTO spaces(owner_id,name,palette) VALUES($1,$2,1) RETURNING id::text`, owner, name)
		id(`INSERT INTO space_memberships(space_id,user_id,name,role) VALUES($1,$2,'o','owner') RETURNING id::text`, s, owner)
		return s
	}
	alone, shared, memberHome := space(owner, "Alone"), space(owner, "Shared"), space(member, "Mine")
	id(`INSERT INTO space_memberships(space_id,user_id,name,role) VALUES($1,$2,'m','member') RETURNING id::text`, shared, member)
	fill := func(s string) (task, dead string) {
		task, dead = newUUID(), newUUID()
		id(`INSERT INTO tasks(id,space_id,updated_at,revision,updated_by,data) VALUES($1,$2,now()-interval '1 hour',5,$3,'{"schema":1,"title":"t"}') RETURNING id::text`, task, s, owner)
		id(`INSERT INTO notes(id,space_id,updated_at,revision,updated_by,data,title,body,text_updated_at,text_revision,text_hash,text_by,text_accepted_at,blobs)
VALUES($1,$2,now()-interval '1 hour',5,$3,'{"schema":1,"type":"note"}','n','b',now()-interval '1 hour',5,sha256('x'),$3,now(),'[]') RETURNING id::text`, newUUID(), s, owner)
		id(`INSERT INTO content_tombstones(kind,id,space_id,deleted_at,revision) VALUES('task',$1,$2,now()-interval '1 hour',6) RETURNING id::text`, dead, s)
		return task, dead
	}
	_, aloneDead := fill(alone)
	sharedTask, _ := fill(shared)
	if _, err = store.DB.Exec(`UPDATE sync_counter SET revision=9`); err != nil {
		t.Fatal(err)
	}
	for range 2 {
		if err = postgres.Migrate(ctx, store.DB); err != nil {
			t.Fatal(err)
		}
	}
	server := documented(t, httptest.NewServer(httpapi.New(store, slog.New(slog.NewTextHandler(io.Discard, nil)))))
	t.Cleanup(server.Close)
	f := &fixture{t, store, server}
	session := func(user string) string {
		tokens, err := store.IssueSession(ctx, user, "x")
		if err != nil {
			t.Fatal(err)
		}
		return tokens.AccessToken
	}
	o, m := session(owner), session(member)
	got := f.pull(o, 0)
	if len(got.Notes) != 2 || len(got.Tasks) != 2 {
		t.Fatalf("after 019: %+v", got)
	}
	want := map[string]string{alone: f.membershipOf(o, alone), shared: ""}
	for _, n := range got.Notes {
		wantMaker(t, "a note from before", n.CreatedBy, want[n.Space])
	}
	for _, k := range got.Tasks {
		wantMaker(t, "a task from before", k.CreatedBy, want[k.Space])
		if k.ID != sharedTask {
			continue
		}
		if r := f.round(m, roundWire{Tasks: []taskWire{takenTask(k, memberHome)}}).Outcomes[0]; r.Task == nil || r.Task.Space != shared {
			t.Fatalf("the member takes a task of an unknown maker: %+v", r)
		}
		if r := f.round(o, roundWire{Tasks: []taskWire{takenTask(k, alone)}}).Outcomes[0]; r.Task == nil || r.Task.Space != alone {
			t.Fatalf("the owner takes it: %+v", r)
		}
	}
	back := aTask(alone, "Back")
	back.ID, back.Base, back.At = aloneDead, 6, time.Now().UTC()
	wantMaker(t, "deleted before 019, back after", f.round(o, roundWire{Tasks: []taskWire{back}}).Outcomes[0].Task.CreatedBy, want[alone])
}
