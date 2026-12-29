package cloud

import (
	"strings"
	"time"
	"unicode"
)

// The GitHub issues assigned to an account, as tasks (docs/API.md, "Issue di GitHub"): what the two sides agree on.
// GitHub's side is in internal/github, the storage in internal/postgres/github.go.

// The states of a GitHub connection.
const (
	// GitHubPending: GitHub gave a code, and the person has yet to type it there.
	GitHubPending = "pending"
	GitHubActive  = "active"
	// GitHubEnded: it has to be made again. Its Problem says why.
	GitHubEnded = "ended"
)

// Why a connection ended, or what is wrong with an active one.
const (
	GitHubCodeExpired = "code_expired"
	GitHubDenied      = "denied"
	// GitHubSignedOut: GitHub no longer takes the tokens, or this server can no longer open them.
	GitHubSignedOut = "signed_out"
	// GitHubUnreachable: the last round failed. The next one may not.
	GitHubUnreachable = "unreachable"
)

// GitHubConnection is a connection as its account sees it, without its secrets.
type GitHubConnection struct {
	State, Problem string
	// UserCode, VerificationURL and CodeExpiresAt are there only while it is pending.
	UserCode, VerificationURL string
	CodeExpiresAt             time.Time
	Login                     string
	// SpaceID is where new issues go, ProjectID the project they go in; empty for none. The space is none too when
	// it is no longer the account's alone.
	SpaceID, ProjectID string
	Installed          bool
	// Issues is how many tasks to do follow an issue; SyncedAt is zero before the first round.
	Issues   int
	SyncedAt time.Time
}

// GitHubCode is what GitHub gives to connect an account: the code the person types there, and the sealed one this
// server asks for the tokens with.
type GitHubCode struct {
	UserCode, VerificationURL string
	ExpiresAt                 time.Time
	Secret                    []byte
}

// GitHubTurn is a connection whose round has come, taken by one process until Claim.
type GitHubTurn struct {
	UserID, State string
	Secret        []byte
	CodeExpired   bool
	// GitHubID is the person's ID on GitHub, 0 while pending.
	GitHubID int64
	// Claim also names the round: what it writes counts only while the connection still has it.
	Claim time.Time
}

// GitHubOutcome is how a turn ends.
type GitHubOutcome struct {
	// Ended: the connection is over, for Problem. Without it, Problem is what went wrong this time.
	Ended   bool
	Problem string
	// Synced: the round went through, and Installed is what it saw.
	Synced, Installed bool
	// After is how long until the next one, 0 for its usual time.
	After time.Duration
}

// Issue is an issue as GitHub has it now.
type Issue struct {
	ID     int64
	Repo   string // "owner/name"
	Number int
	Title  string
	URL    string
	Closed bool
	// Assigned: to the person who connected.
	Assigned bool
}

// IssueLink is an issue and its task: what the two sides last agreed on, and how the task is now.
type IssueLink struct {
	IssueID int64
	Repo    string
	Number  int
	// Title and Closed are the issue's, as the two sides last agreed on them.
	Title  string
	Closed bool
	// Refused: GitHub would not take the state of the task, which is not asked again until it changes back.
	Refused bool
	// Lost: GitHub no longer shows the issue.
	Lost bool
	// Alive: the task exists where the account can change it. Done is its state.
	Alive, Done bool
}

// IssueFinding is what a round learned about an issue.
type IssueFinding struct {
	Issue Issue
	// Was is the ID of the link it is about, 0 for an issue without one. It is Issue.ID, unless the issue moved to
	// another repository.
	Was int64
	// Told: GitHub just took the state of the task, which is now the issue's.
	Told bool
	// Refused and Lost are as in IssueLink. With Lost, there is no Issue.
	Refused, Lost bool
}

// IssueEffect is what a finding does to the task.
type IssueEffect struct {
	Rename, Close, Reopen bool
	// Release: the issue is no longer the person's, and the task no longer follows it.
	Release bool
}

// Ahead reports whether the task has a state GitHub has yet to be told: it moved since the two sides agreed.
func (l IssueLink) Ahead() bool { return l.Alive && l.Done != l.Closed && !l.Refused && !l.Lost }

// Settled reports whether the issue, as it is now, teaches the link nothing.
func (l IssueLink) Settled(i Issue) bool {
	return !l.Lost && l.IssueID == i.ID && l.Repo == i.Repo && l.Number == i.Number && l.Title == i.Title && l.Closed == i.Closed &&
		(i.Assigned || i.Closed)
}

// Settle is the link after a finding, and what the finding does to the task.
//
// Only the side left behind moves. An issue that is no longer as agreed takes the task with it, when the task still
// is; there is no conflict to solve, for with two states two sides that both moved moved to the same one. A task that
// moved alone waits: the next round tells GitHub (Ahead). A task that is gone keeps its link as it was: a device can
// bring it back, and it goes on from there.
func (l IssueLink) Settle(f IssueFinding) (IssueLink, IssueEffect) {
	if f.Lost {
		l.Lost = true
		return l, IssueEffect{}
	}
	i := f.Issue
	l.IssueID, l.Repo, l.Number, l.Lost = i.ID, i.Repo, i.Number, false
	if !l.Alive {
		return l, IssueEffect{}
	}
	if !i.Closed && !i.Assigned {
		return l, IssueEffect{Release: true}
	}
	do := IssueEffect{Rename: i.Title != l.Title}
	if i.Closed != l.Closed {
		if !f.Told && l.Done == l.Closed {
			do.Close, do.Reopen = i.Closed, !i.Closed
			l.Done = i.Closed
		}
		l.Refused = false
	}
	l.Title, l.Closed = i.Title, i.Closed
	l.Refused = (l.Refused || f.Refused) && l.Done != l.Closed
	return l, do
}

// IssueTitle is the title of an issue as a task can take it: one line, no more than 500 characters, never empty.
func IssueTitle(i Issue) string {
	apart := func(r rune) bool { return unicode.IsSpace(r) || unicode.IsControl(r) }
	title := strings.Join(strings.FieldsFunc(strings.ToValidUTF8(i.Title, ""), apart), " ")
	if title == "" {
		return i.Repo
	}
	if runes := []rune(title); len(runes) > 500 {
		title = string(runes[:499]) + "…"
	}
	return title
}

// CloseTask completes a task for good, whatever its recurrence: its issue was closed, and does not come back on the
// next date.
func CloseTask(data []byte, today time.Time) []byte {
	if ReadTask(data).Recurrence != nil {
		data = ChangeTask(data, TaskChange{Recurrence: Cleared[Recurrence]()}, today)
	}
	out, _, _, _ := CompleteTask(data, today)
	return out
}
