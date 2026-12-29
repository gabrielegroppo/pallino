package postgres

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// The GitHub issues of an account (docs/API.md, "Issue di GitHub"). Migration 019. The first half answers the account,
// with its session (httpapi.GitHubStore); the second serves the rounds of internal/github, which no session asks for
// (github.Store).

// ---- the connection, for its account

// gitHubPlace is where new issues go, if they can go anywhere: the space of the membership chosen, while the account
// is alone in it, and the project, while it is there.
const gitHubPlace = `LEFT JOIN space_memberships m ON m.id=c.membership_id AND NOT EXISTS(SELECT 1 FROM space_memberships o WHERE o.space_id=m.space_id AND o.id<>m.id)
LEFT JOIN projects p ON p.id=c.project_id AND p.space_id=m.space_id`

// issueTasks are the links whose task is alive in a space their account is in.
const issueTasks = `github_issues g JOIN tasks k ON k.id=g.task_id JOIN space_memberships km ON km.space_id=k.space_id AND km.user_id=g.user_id`

const taskIsDone = `coalesce(k.data->'done'='true'::jsonb,false)`

func gitHubConnection(ctx context.Context, tx *sql.Tx, user string) (*cloud.GitHubConnection, error) {
	c := &cloud.GitHubConnection{}
	var expires, synced sql.NullTime
	err := tx.QueryRowContext(ctx, `SELECT c.state,c.problem,c.user_code,c.verification_url,c.code_expires_at,c.login,c.installed,c.synced_at,coalesce(m.space_id::text,''),coalesce(p.id::text,''),
(SELECT count(*) FROM `+issueTasks+` WHERE g.user_id=c.user_id AND NOT g.lost AND NOT `+taskIsDone+`)
FROM github_connections c `+gitHubPlace+` WHERE c.user_id=$1`, user).
		Scan(&c.State, &c.Problem, &c.UserCode, &c.VerificationURL, &expires, &c.Login, &c.Installed, &synced, &c.SpaceID, &c.ProjectID, &c.Issues)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	c.CodeExpiresAt, c.SyncedAt = expires.Time.UTC(), synced.Time.UTC()
	return c, nil
}

// GitHub is a read: the connection of the account, nil when it has none.
func (s *Store) GitHub(ctx context.Context, token []byte) (*cloud.GitHubConnection, error) {
	var out *cloud.GitHubConnection
	err := s.read(ctx, token, func(tx *sql.Tx, p cloud.Principal) error {
		var err error
		out, err = gitHubConnection(ctx, tx, p.UserID)
		return err
	})
	return out, err
}

// aloneIn is the membership of user in space, for its issues to go there: ErrNotFound for a space the account is not
// in, ErrSpaceShared for one it is not alone in, InvalidField "project_id" for a project (not "") of another space.
func aloneIn(ctx context.Context, tx *sql.Tx, user, space, project string) (string, error) {
	var membership string
	var shared bool
	err := tx.QueryRowContext(ctx, `SELECT m.id::text,EXISTS(SELECT 1 FROM space_memberships o WHERE o.space_id=m.space_id AND o.id<>m.id) FROM space_memberships m WHERE m.space_id=$1 AND m.user_id=$2`, space, user).Scan(&membership, &shared)
	if errors.Is(err, sql.ErrNoRows) {
		return "", cloud.ErrNotFound
	}
	if err != nil {
		return "", err
	}
	if shared {
		return "", cloud.ErrSpaceShared
	}
	if project != "" {
		ok, err := linkIn(ctx, tx, "projects", project, space)
		if err != nil {
			return "", err
		}
		if !ok {
			return "", cloud.InvalidField{Field: "project_id"}
		}
	}
	return membership, nil
}

// MoveGitHub is a write: where new issues go from now on. ErrNotFound without a connection, then aloneIn.
func (s *Store) MoveGitHub(ctx context.Context, token []byte, space, project string) (*cloud.GitHubConnection, error) {
	var out *cloud.GitHubConnection
	err := s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		membership, err := aloneIn(ctx, tx, p.UserID, space, project)
		if err != nil {
			return err
		}
		// The issues that were waiting for a place are taken at once.
		if _, err = tx.ExecContext(ctx, `UPDATE github_connections SET membership_id=$2,project_id=$3,next_at=CASE WHEN state='active' THEN now() ELSE next_at END WHERE user_id=$1`, p.UserID, membership, nullUUID(project)); err != nil {
			return err
		}
		out, err = gitHubConnection(ctx, tx, p.UserID)
		if err == nil && out == nil {
			err = cloud.ErrNotFound
		}
		return err
	})
	return out, err
}

// StartGitHub is a write: a pending connection with the code GitHub gave, in place of one that is not active
// (ErrAlreadyConnected). The links of an earlier connection stay, and are taken up again.
func (s *Store) StartGitHub(ctx context.Context, token []byte, space, project string, code cloud.GitHubCode) (*cloud.GitHubConnection, error) {
	var out *cloud.GitHubConnection
	err := s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		membership, err := aloneIn(ctx, tx, p.UserID, space, project)
		if err != nil {
			return err
		}
		done, err := tx.ExecContext(ctx, `INSERT INTO github_connections(user_id,state,secret,user_code,verification_url,code_expires_at,membership_id,project_id)
VALUES($1,'pending',$2,$3,$4,$5,$6,$7) ON CONFLICT (user_id) DO UPDATE SET state='pending',problem='',secret=EXCLUDED.secret,user_code=EXCLUDED.user_code,
verification_url=EXCLUDED.verification_url,code_expires_at=EXCLUDED.code_expires_at,membership_id=EXCLUDED.membership_id,project_id=EXCLUDED.project_id,
github_id=0,login='',installed=false,next_at=now(),claimed_until=NULL,synced_at=NULL WHERE github_connections.state<>'active'`,
			p.UserID, code.Secret, code.UserCode, code.VerificationURL, code.ExpiresAt, membership, nullUUID(project))
		if err != nil {
			return err
		}
		if n, err := done.RowsAffected(); err != nil {
			return err
		} else if n == 0 {
			return cloud.ErrAlreadyConnected
		}
		out, err = gitHubConnection(ctx, tx, p.UserID)
		return err
	})
	return out, err
}

// SyncGitHub is a write: the next round comes now. ErrNotFound without an active connection.
func (s *Store) SyncGitHub(ctx context.Context, token []byte) error {
	return s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		done, err := tx.ExecContext(ctx, `UPDATE github_connections SET next_at=now() WHERE user_id=$1 AND state='active'`, p.UserID)
		return oneRow(done, err, cloud.ErrNotFound)
	})
}

// DisconnectGitHub is a write: the connection goes with its tokens. The tasks stay, and so do their links, for the
// day the account connects again.
func (s *Store) DisconnectGitHub(ctx context.Context, token []byte) error {
	return s.write(ctx, token, func(tx *sql.Tx, p cloud.Principal, _ *writing) error {
		_, err := tx.ExecContext(ctx, `DELETE FROM github_connections WHERE user_id=$1`, p.UserID)
		return err
	})
}

// oneRow is err, or none when the statement found no row to write.
func oneRow(done sql.Result, err, none error) error {
	if err != nil {
		return err
	}
	if n, err := done.RowsAffected(); err != nil {
		return err
	} else if n == 0 {
		return none
	}
	return nil
}

// ---- the rounds
//
// What a round keeps of its connection (tokens, times) goes straight to its row: it decides nobody's access and touches
// no content, so it does not wait for the shared lock. Every one of these writes holds only while the connection still
// has the round's claim: one disconnected, or connected again, meanwhile is left alone (ErrConflict).

func seconds(d time.Duration) float64 { return d.Seconds() }

// TakeGitHubTurn takes the connection whose round is most overdue, for hold, and plans the next one in every; nil when
// there is none. A round is due when its time comes, and as soon as a task has something to tell GitHub, unless
// the last round failed.
func (s *Store) TakeGitHubTurn(ctx context.Context, hold, every time.Duration) (*cloud.GitHubTurn, error) {
	t := &cloud.GitHubTurn{}
	err := s.DB.QueryRowContext(ctx, `UPDATE github_connections SET claimed_until=now()+make_interval(secs=>$1),next_at=now()+make_interval(secs=>$2)
WHERE user_id=(SELECT c.user_id FROM github_connections c WHERE c.state<>'ended' AND (c.claimed_until IS NULL OR c.claimed_until<=now())
 AND (c.next_at<=now() OR (c.state='active' AND c.problem='' AND EXISTS(SELECT 1 FROM `+issueTasks+` WHERE g.user_id=c.user_id AND NOT g.refused AND NOT g.lost AND g.closed<>`+taskIsDone+`)))
 ORDER BY c.next_at,c.user_id LIMIT 1 FOR UPDATE OF c SKIP LOCKED)
RETURNING user_id::text,state,secret,coalesce(code_expires_at<=now(),false),github_id,claimed_until`, seconds(hold), seconds(every)).
		Scan(&t.UserID, &t.State, &t.Secret, &t.CodeExpired, &t.GitHubID, &t.Claim)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, nil
	}
	return t, err
}

// NextGitHubTurn is how long until the time of the next round, or most when nothing is planned before.
func (s *Store) NextGitHubTurn(ctx context.Context, most time.Duration) (time.Duration, error) {
	var wait sql.NullFloat64
	err := s.DB.QueryRowContext(ctx, `SELECT extract(epoch FROM min(greatest(next_at,claimed_until))-now())::float8 FROM github_connections WHERE state<>'ended'`).Scan(&wait)
	if err != nil || !wait.Valid || wait.Float64 > most.Seconds() {
		return most, err
	}
	return max(0, time.Duration(wait.Float64*float64(time.Second))), nil
}

// KeepGitHubSecret replaces what the connection keeps sealed.
func (s *Store) KeepGitHubSecret(ctx context.Context, t *cloud.GitHubTurn, secret []byte) error {
	done, err := s.DB.ExecContext(ctx, `UPDATE github_connections SET secret=$3 WHERE user_id=$1 AND claimed_until=$2`, t.UserID, t.Claim, secret)
	return oneRow(done, err, cloud.ErrConflict)
}

// ActivateGitHub: the person authorized the connection, and is id and login on GitHub.
func (s *Store) ActivateGitHub(ctx context.Context, t *cloud.GitHubTurn, secret []byte, id int64, login string) error {
	done, err := s.DB.ExecContext(ctx, `UPDATE github_connections SET state='active',problem='',secret=$3,github_id=$4,login=$5,user_code='',verification_url='',code_expires_at=NULL
WHERE user_id=$1 AND claimed_until=$2`, t.UserID, t.Claim, secret, id, login)
	return oneRow(done, err, cloud.ErrConflict)
}

// EndGitHubTurn gives the connection back.
func (s *Store) EndGitHubTurn(ctx context.Context, t *cloud.GitHubTurn, o cloud.GitHubOutcome) error {
	done, err := s.DB.ExecContext(ctx, `UPDATE github_connections SET claimed_until=NULL,problem=$3,
state=CASE WHEN $4 THEN 'ended' ELSE state END,secret=CASE WHEN $4 THEN NULL ELSE secret END,
synced_at=CASE WHEN $5 THEN now() ELSE synced_at END,installed=CASE WHEN $5 THEN $6 ELSE installed END,
next_at=CASE WHEN $7::float8>0 THEN now()+make_interval(secs=>$7::float8) ELSE next_at END WHERE user_id=$1 AND claimed_until=$2`,
		t.UserID, t.Claim, o.Problem, o.Ended, o.Synced, o.Installed, seconds(o.After))
	return oneRow(done, err, cloud.ErrConflict)
}

// IssueLinks are the issues the account has a task for, and whether there is a place for new ones.
func (s *Store) IssueLinks(ctx context.Context, t *cloud.GitHubTurn) (links []cloud.IssueLink, place bool, err error) {
	// A state GitHub refused, and that the task no longer has, is over: the next change is asked again.
	if _, err = s.DB.ExecContext(ctx, `UPDATE github_issues g SET refused=false FROM tasks k WHERE g.user_id=$1 AND g.refused AND k.id=g.task_id AND g.closed=`+taskIsDone, t.UserID); err != nil {
		return nil, false, err
	}
	if err = s.DB.QueryRowContext(ctx, `SELECT m.id IS NOT NULL FROM github_connections c `+gitHubPlace+` WHERE c.user_id=$1`, t.UserID).Scan(&place); err != nil {
		return nil, false, err
	}
	rows, err := s.DB.QueryContext(ctx, `SELECT g.issue_id,g.repo,g.number,g.title,g.closed,g.refused,g.lost,km.id IS NOT NULL,`+taskIsDone+`
FROM github_issues g LEFT JOIN tasks k ON k.id=g.task_id LEFT JOIN space_memberships km ON km.space_id=k.space_id AND km.user_id=g.user_id WHERE g.user_id=$1 ORDER BY g.issue_id`, t.UserID)
	if err != nil {
		return nil, false, err
	}
	defer rows.Close()
	for rows.Next() {
		var l cloud.IssueLink
		if err = rows.Scan(&l.IssueID, &l.Repo, &l.Number, &l.Title, &l.Closed, &l.Refused, &l.Lost, &l.Alive, &l.Done); err != nil {
			return nil, false, err
		}
		links = append(links, l)
	}
	return links, place, rows.Err()
}

// SettleIssues is a write of the account, made by its connection: what a round found goes to its tasks, like a change
// from one of its devices (agent.go). The links and the tasks are read again under the lock, since they may have moved
// while the round was talking to GitHub, and cloud.IssueLink.Settle decides on what they are now.
func (s *Store) SettleIssues(ctx context.Context, t *cloud.GitHubTurn, found []cloud.IssueFinding, l cloud.Limits) error {
	return s.writeAs(ctx, func(tx *sql.Tx) (cloud.Principal, error) {
		var claimed bool
		err := tx.QueryRowContext(ctx, `SELECT true FROM github_connections WHERE user_id=$1 AND claimed_until=$2 AND state='active' FOR UPDATE`, t.UserID, t.Claim).Scan(&claimed)
		if errors.Is(err, sql.ErrNoRows) {
			err = cloud.ErrConflict
		}
		return cloud.Principal{UserID: t.UserID}, err
	}, func(tx *sql.Tx, p cloud.Principal, w *writing) error {
		st, err := newSyncState(ctx, tx, p.UserID, l, w)
		if err != nil {
			return err
		}
		for _, f := range found {
			if f.Was == 0 {
				err = newIssue(ctx, tx, st, f.Issue)
			} else {
				err = settleIssue(ctx, tx, st, f)
			}
			if err != nil {
				return err
			}
		}
		_, err = settleLinks(ctx, tx, st)
		return err
	})
}

// newIssue makes the task of an issue, if there is a place for it.
func newIssue(ctx context.Context, tx *sql.Tx, st *syncState, i cloud.Issue) error {
	var space, project string
	if err := tx.QueryRowContext(ctx, `SELECT coalesce(m.space_id::text,''),coalesce(p.id::text,'') FROM github_connections c `+gitHubPlace+` WHERE c.user_id=$1`, st.user).Scan(&space, &project); err != nil || space == "" {
		return err
	}
	id, err := newID(ctx, tx)
	if err != nil {
		return err
	}
	data := cloud.NewTaskData(cloud.TaskChange{Title: cloud.Value(cloud.IssueTitle(i)), Desc: cloud.Value(i.URL)}, cloud.Today(st.now))
	revision, err := writeIssueTask(ctx, tx, st, cloud.TaskState{ID: id, SpaceID: space, ProjectID: project, UpdatedAt: st.now, Data: data})
	if err != nil {
		return err
	}
	_, err = tx.ExecContext(ctx, `INSERT INTO github_issues(user_id,issue_id,repo,number,title,closed,task_id,task_revision) VALUES($1,$2,$3,$4,$5,false,$6,$7)`,
		st.user, i.ID, i.Repo, i.Number, i.Title, id, revision)
	return err
}

// settleIssue takes a finding to the link it is about, and to its task.
func settleIssue(ctx context.Context, tx *sql.Tx, st *syncState, f cloud.IssueFinding) error {
	link := cloud.IssueLink{IssueID: f.Was}
	var id string
	var revision int64
	err := tx.QueryRowContext(ctx, `SELECT repo,number,title,closed,refused,lost,task_id::text,task_revision FROM github_issues WHERE user_id=$1 AND issue_id=$2`, st.user, f.Was).
		Scan(&link.Repo, &link.Number, &link.Title, &link.Closed, &link.Refused, &link.Lost, &id, &revision)
	if err != nil {
		return err
	}
	look, err := taskAt(ctx, tx, st.user, id, true)
	if err != nil {
		return err
	}
	task := look.task
	if task != nil {
		link.Alive, link.Done = true, cloud.ReadTask(task.Data).Done
	}
	link, do := link.Settle(f)
	untouched := task != nil && task.Revision == revision
	if do.Release {
		if untouched {
			if err = dropIssueTask(ctx, tx, st, task); err != nil {
				return err
			}
		}
		_, err = tx.ExecContext(ctx, `DELETE FROM github_issues WHERE user_id=$1 AND issue_id=$2`, st.user, f.Was)
		return err
	}
	if do != (cloud.IssueEffect{}) {
		data := task.Data
		if do.Rename {
			data = cloud.ChangeTask(data, cloud.TaskChange{Title: cloud.Value(cloud.IssueTitle(f.Issue))}, cloud.Today(st.now))
		}
		if do.Close {
			data = cloud.CloseTask(data, cloud.Today(st.now))
		}
		if do.Reopen {
			data, _ = cloud.ReopenTask(data)
		}
		written, err := writeIssueTask(ctx, tx, st, cloud.TaskState{
			ID: id, SpaceID: task.SpaceID, ProjectID: task.ProjectID, NoteID: task.NoteID, ParentID: task.ParentID,
			UpdatedAt: st.now, BaseRevision: task.Revision, Data: data,
		})
		if err != nil {
			return err
		}
		if untouched {
			revision = written
		}
	}
	_, err = tx.ExecContext(ctx, `UPDATE github_issues SET issue_id=$3,repo=$4,number=$5,title=$6,closed=$7,refused=$8,lost=$9,task_revision=$10 WHERE user_id=$1 AND issue_id=$2`,
		st.user, f.Was, link.IssueID, link.Repo, link.Number, link.Title, link.Closed, link.Refused, link.Lost, revision)
	return err
}

// writeIssueTask writes a task and returns its revision.
func writeIssueTask(ctx context.Context, tx *sql.Tx, st *syncState, t cloud.TaskState) (int64, error) {
	o, err := writeTask(ctx, tx, st, t)
	if err == nil {
		err = settled(o)
	}
	if err != nil {
		return 0, fmt.Errorf("the task of an issue: %w", err)
	}
	return o.Task.Revision, nil
}

// dropIssueTask deletes a task nobody but this server ever wrote, unless someone gave it subtasks.
func dropIssueTask(ctx context.Context, tx *sql.Tx, st *syncState, t *cloud.Task) error {
	var parent bool
	if err := tx.QueryRowContext(ctx, `SELECT EXISTS(SELECT 1 FROM tasks WHERE parent_id=$1)`, t.ID).Scan(&parent); err != nil || parent {
		return err
	}
	o, err := deleteTask(ctx, tx, st, cloud.Deletion{Kind: cloud.KindTask, ID: t.ID, DeletedAt: st.now, BaseRevision: t.Revision})
	if err == nil {
		err = settled(o)
	}
	return err
}
