package httpapi_test

import (
	"testing"
	"time"
)

// Writes that ask not to be decided by time (if_unchanged): the optimistic lock of the synchronization. A client that
// can join two changes sends the revision it started from, and is told when somebody else wrote since, instead of one
// of the two being dropped. docs/API.md, "Se nessuno ha cambiato il record".

// Two members change a task from the same revision, and the second one asks.
//
//   - Mario raises the priority: "settled".
//   - Luca moves the deadline from the revision before, later than Mario: without asking he would win whole. Asking,
//     the outcome is "conflict" with the task as Mario left it and who wrote it; nothing is written, no head moves.
//   - Luca joins the two and sends them from the revision the outcome gave: "settled", with both changes, and Mario
//     receives them.
func TestTaskConflictIsToldAndJoined(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("mario", "luca")
	mario, luca := tokens[0], tokens[1]
	task := aTask(space, "Relazione")
	task.At = past(time.Hour)
	task.Data = object(map[string]any{"schema": 1, "title": "Relazione", "prio": 4, "deadline": "2027-01-10"})
	r := f.round(mario, roundWire{Tasks: []taskWire{task}}).Outcomes[0].Task.Revision

	higher := task
	higher.Base, higher.If, higher.At = r, true, past(10*time.Minute)
	higher.Data = object(map[string]any{"schema": 1, "title": "Relazione", "prio": 1, "deadline": "2027-01-10"})
	first := f.round(mario, roundWire{Tasks: []taskWire{higher}}).Outcomes[0]
	if first.Code != "settled" || first.Task == nil || !sameJSON(first.Task.Data, higher.Data) {
		t.Fatalf("a write from what the server has: %+v", first)
	}

	later := task
	later.Base, later.If, later.At = r, true, past(time.Minute)
	later.Data = object(map[string]any{"schema": 1, "title": "Relazione", "prio": 4, "deadline": "2027-01-12"})
	a := f.round(luca, roundWire{Tasks: []taskWire{later}})
	o := a.Outcomes[0]
	if o.Code != "conflict" || o.Reason != "" || o.Task == nil || o.Task.Revision != first.Task.Revision || !sameJSON(o.Task.Data, higher.Data) ||
		o.Task.UpdatedBy == nil || *o.Task.UpdatedBy != f.membershipOf(mario, space) || o.Deleted != nil {
		t.Fatalf("a stale write that asks: %+v %+v", o, o.Task)
	}
	if head := f.round(mario, roundWire{}).Revision; a.Revision != head || head != first.Task.Revision {
		t.Fatalf("a held write moved a head: %d, %d, want %d", a.Revision, head, first.Task.Revision)
	}

	joined := later
	joined.Base = o.Task.Revision
	joined.Data = object(map[string]any{"schema": 1, "title": "Relazione", "prio": 1, "deadline": "2027-01-12"})
	if o = f.round(luca, roundWire{Tasks: []taskWire{joined}}).Outcomes[0]; o.Code != "settled" || !sameJSON(o.Task.Data, joined.Data) {
		t.Fatalf("the two changes joined: %+v", o)
	}
	if down := f.pull(mario, first.Task.Revision).Tasks; len(down) != 1 || !sameJSON(down[0].Data, joined.Data) {
		t.Fatalf("Mario received %+v", down)
	}
}

// What is not a conflict, though the base is behind.
//
//   - The same write again, as after an answer that got lost: "settled", no revision.
//   - The same value another device already set.
//   - A new task: there is nothing to conflict with.
//   - A write that doesn't ask: time decides, as for every client from before.
func TestIfUnchangedHoldsOnlyWhatDiffers(t *testing.T) {
	f := newFixture(t)
	_, a := f.account("owner")
	b := f.device("owner")
	space := f.space(a.AccessToken, "Tasks").ID
	task := aTask(space, "Write")
	task.If = true
	made := f.round(a.AccessToken, roundWire{Tasks: []taskWire{task}}).Outcomes[0]
	if made.Code != "settled" || made.Task == nil {
		t.Fatalf("a new task that asks: %+v", made)
	}
	done := task
	done.Base, done.At = made.Task.Revision, past(30*time.Second)
	done.Data = object(map[string]any{"schema": 1, "title": "Write", "done": true})
	first := f.round(a.AccessToken, roundWire{Tasks: []taskWire{done}})
	again := f.round(a.AccessToken, roundWire{Tasks: []taskWire{done}})
	if o := again.Outcomes[0]; o.Code != "settled" || again.Revision != first.Revision || o.Task.Revision != first.Outcomes[0].Task.Revision {
		t.Fatalf("the same write again: %+v", o)
	}
	other := done
	other.At = past(time.Second)
	if o := f.round(b, roundWire{Tasks: []taskWire{other}}).Outcomes[0]; o.Code != "settled" || o.Task.Revision != first.Outcomes[0].Task.Revision {
		t.Fatalf("the same value from another device: %+v", o)
	}
	old := task
	old.If, old.Base, old.At = false, made.Task.Revision, past(time.Second)
	old.Data = object(map[string]any{"schema": 1, "title": "Rewrite", "done": false})
	if o := f.round(b, roundWire{Tasks: []taskWire{old}}).Outcomes[0]; o.Code != "settled" || !sameJSON(o.Task.Data, old.Data) {
		t.Fatalf("a client from before: %+v", o)
	}
}

// One member deletes a task while the other changes it: who comes second is told, whichever they did.
//
//   - Deleting what was changed since, even later than the change: "conflict" with the task, which stays.
//   - Changing what was deleted since, even later than the deletion: "conflict" with the tombstone; the task doesn't
//     come back by itself. Sent again from the tombstone's revision, it does.
//   - Deleting what was already deleted is no conflict.
func TestDeletionAndChangeTellWhoComesSecond(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("mario", "luca")
	mario, luca := tokens[0], tokens[1]
	task := aTask(space, "Relazione")
	task.At = past(time.Hour)
	r := f.round(mario, roundWire{Tasks: []taskWire{task}}).Outcomes[0].Task.Revision
	changed := task
	changed.Base, changed.If, changed.At = r, true, past(10*time.Minute)
	changed.Data = object(map[string]any{"schema": 1, "title": "Relazione finale", "done": false})
	now := f.round(mario, roundWire{Tasks: []taskWire{changed}}).Outcomes[0].Task.Revision

	o := f.round(luca, roundWire{Deleted: []goneWire{{Kind: "task", ID: task.ID, At: past(time.Minute), Base: r, If: true}}}).Outcomes[0]
	if o.Code != "conflict" || o.Task == nil || o.Task.Revision != now || o.Deleted != nil {
		t.Fatalf("deleting what changed since: %+v", o)
	}
	o = f.round(luca, roundWire{Deleted: []goneWire{{Kind: "task", ID: task.ID, At: past(time.Minute), Base: now, If: true}}}).Outcomes[0]
	if o.Code != "settled" || o.Deleted == nil || o.Task != nil {
		t.Fatalf("deleting it anyway: %+v", o)
	}
	gone := o.Deleted.Revision
	if o = f.round(mario, roundWire{Deleted: []goneWire{{Kind: "task", ID: task.ID, At: past(time.Second), Base: now, If: true}}}).Outcomes[0]; o.Code != "settled" || o.Deleted == nil {
		t.Fatalf("deleting it twice: %+v", o)
	}
	again := changed
	again.Base, again.At = now, time.Now().UTC()
	again.Data = object(map[string]any{"schema": 1, "title": "Relazione finale", "done": true})
	if o = f.round(mario, roundWire{Tasks: []taskWire{again}}).Outcomes[0]; o.Code != "conflict" || o.Task != nil || o.Deleted == nil || o.Deleted.Revision != gone {
		t.Fatalf("changing what was deleted: %+v", o)
	}
	again.Base = gone
	if o = f.round(mario, roundWire{Tasks: []taskWire{again}}).Outcomes[0]; o.Code != "settled" || o.Task == nil || !sameJSON(o.Task.Data, again.Data) {
		t.Fatalf("bringing it back: %+v", o)
	}
}

// A task held in a request that also deletes the space it leaves goes to the new space as it is, and isn't lost: the
// outcome is still "conflict", with the task where it now is.
func TestHeldTaskStillLeavesADeletedSpace(t *testing.T) {
	f := newFixture(t)
	_, a := f.account("owner")
	from, to := f.space(a.AccessToken, "From"), f.space(a.AccessToken, "To")
	task := aTask(from.ID, "Write")
	r := f.round(a.AccessToken, roundWire{Tasks: []taskWire{task}}).Outcomes[0].Task.Revision
	done := task
	done.Base, done.At = r, past(30*time.Second)
	done.Data = object(map[string]any{"schema": 1, "title": "Write", "done": true})
	f.round(a.AccessToken, roundWire{Tasks: []taskWire{done}})
	moved := task
	moved.Space, moved.Base, moved.If, moved.At = to.ID, r, true, past(time.Second)
	o := f.round(a.AccessToken, roundWire{Tasks: []taskWire{moved}, DeletedSpaces: []tombstoneJSON{{ID: from.ID, DeletedAt: time.Now().UTC()}}}).Outcomes[0]
	if o.Code != "conflict" || o.Task == nil || o.Task.Space != to.ID || !sameJSON(o.Task.Data, done.Data) {
		t.Fatalf("a held task out of a deleted space: %+v %+v", o, o.Task)
	}
}

// Of a note, header and text ask each for itself.
//
//   - Header held, text good: "conflict", the text is saved, the header isn't; the outcome has no text.
//   - Text held: "conflict" with the server's text, and no version is kept of the one sent: the client has it.
//   - Deleting a note changed since: "conflict" with the note.
//   - if_unchanged on the deletion of a project: 400.
func TestNotePartsAreHeldApart(t *testing.T) {
	f := newFixture(t)
	space, tokens := f.shared("mario", "luca")
	mario, luca := tokens[0], tokens[1]
	note := aNote(space, "Spesa", "latte")
	note.At, note.Text.UpdatedAt = past(time.Hour), past(time.Hour)
	made := f.round(mario, roundWire{Notes: []noteWire{note}}).Outcomes[0].Note
	pinned := note
	pinned.Text, pinned.Base, pinned.At = nil, made.Revision, past(10*time.Minute)
	pinned.Data = object(map[string]any{"schema": 1, "type": "note", "pinned": true, "archived": false, "tags": []string{}})
	now := f.round(mario, roundWire{Notes: []noteWire{pinned}}).Outcomes[0].Note

	both := note
	both.Base, both.If, both.At = made.Revision, true, past(time.Minute)
	both.Data = object(map[string]any{"schema": 1, "type": "note", "pinned": false, "archived": false, "tags": []string{"casa"}})
	both.Text = &noteTextWire{Title: "Spesa", Body: "latte\npane", UpdatedAt: past(time.Minute), Base: made.TextRevision, If: true, Blobs: []blobRefWire{}}
	o := f.round(luca, roundWire{Notes: []noteWire{both}}).Outcomes[0]
	if o.Code != "conflict" || o.Note == nil || o.Note.Text != nil || !sameJSON(o.Note.Data, pinned.Data) || o.Note.TextRevision <= now.TextRevision {
		t.Fatalf("header held, text saved: %+v %+v", o, o.Note)
	}
	saved := o.Note

	text := note
	text.Base, text.If, text.Data = saved.Revision, true, pinned.Data
	text.Text = &noteTextWire{Title: "Spesa", Body: "latte\nuova", UpdatedAt: past(time.Second), Base: made.TextRevision, If: true, Blobs: []blobRefWire{}}
	versions := len(f.versions(mario, note.ID))
	o = f.round(mario, roundWire{Notes: []noteWire{text}}).Outcomes[0]
	if o.Code != "conflict" || o.SavedVersion != "" || o.Note == nil || o.Note.Text == nil || o.Note.Text.Body != "latte\npane" || o.Note.TextRevision != saved.TextRevision {
		t.Fatalf("text held: %+v %+v", o, o.Note)
	}
	if n := len(f.versions(mario, note.ID)); n != versions {
		t.Fatalf("a held text left a version: %d, had %d", n, versions)
	}

	o = f.round(luca, roundWire{Deleted: []goneWire{{Kind: "note", ID: note.ID, At: time.Now().UTC(), Base: made.Revision, If: true}}}).Outcomes[0]
	if o.Code != "conflict" || o.Note == nil || o.Deleted != nil {
		t.Fatalf("deleting a note that changed: %+v", o)
	}
	f.call("POST", "/v1/sync", roundWire{Deleted: []goneWire{{Kind: "project", ID: newUUID(), At: past(time.Minute), If: true}}}, mario, 400)
}
