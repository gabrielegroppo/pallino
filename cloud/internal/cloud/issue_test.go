package cloud

import (
	"strings"
	"testing"
)

// One row per line of the table of docs/API.md, "Che cosa si sincronizza": how the two sides were left, how the task
// is, what GitHub says.
func TestIssueLinkSettles(t *testing.T) {
	agreed := IssueLink{IssueID: 1, Repo: "ada/engine", Number: 7, Title: "Fix it", Alive: true}
	link := func(change func(*IssueLink)) IssueLink { l := agreed; change(&l); return l }
	issue := func(change func(*Issue)) IssueFinding {
		i := Issue{ID: 1, Repo: "ada/engine", Number: 7, Title: "Fix it", Assigned: true}
		change(&i)
		return IssueFinding{Issue: i, Was: 1}
	}
	same, closed := func(*Issue) {}, func(i *Issue) { i.Closed = true }
	told := issue(closed)
	told.Told = true
	refused := issue(same)
	refused.Refused = true
	cases := []struct {
		name  string
		link  IssueLink
		found IssueFinding
		want  IssueLink
		do    IssueEffect
	}{
		{"nothing changed", agreed, issue(same), agreed, IssueEffect{}},
		{"the issue has another title", agreed, issue(func(i *Issue) { i.Title = "Fix them" }),
			link(func(l *IssueLink) { l.Title = "Fix them" }), IssueEffect{Rename: true}},
		{"the issue is closed", agreed, issue(closed), link(func(l *IssueLink) { l.Closed, l.Done = true, true }), IssueEffect{Close: true}},
		{"the issue is open again", link(func(l *IssueLink) { l.Closed, l.Done = true, true }), issue(same), agreed, IssueEffect{Reopen: true}},
		{"both were closed", link(func(l *IssueLink) { l.Done = true }), issue(closed), link(func(l *IssueLink) { l.Closed, l.Done = true, true }), IssueEffect{}},
		{"only the task was completed", link(func(l *IssueLink) { l.Done = true }), issue(same), link(func(l *IssueLink) { l.Done = true }), IssueEffect{}},
		{"GitHub took the completion", link(func(l *IssueLink) { l.Done = true }), told, link(func(l *IssueLink) { l.Closed, l.Done = true, true }), IssueEffect{}},
		{"the task was reopened while GitHub took the completion", agreed, told, link(func(l *IssueLink) { l.Closed = true }), IssueEffect{}},
		{"GitHub refused the completion", link(func(l *IssueLink) { l.Done = true }), refused, link(func(l *IssueLink) { l.Done, l.Refused = true, true }), IssueEffect{}},
		{"a refused completion taken back", link(func(l *IssueLink) { l.Refused = true }), issue(same), agreed, IssueEffect{}},
		{"a refused completion that happened there too", link(func(l *IssueLink) { l.Done, l.Refused = true, true }), issue(closed),
			link(func(l *IssueLink) { l.Closed, l.Done = true, true }), IssueEffect{}},
		{"no longer assigned", agreed, issue(func(i *Issue) { i.Assigned = false }), agreed, IssueEffect{Release: true}},
		{"closed and no longer assigned", agreed, issue(func(i *Issue) { i.Closed, i.Assigned = true, false }),
			link(func(l *IssueLink) { l.Closed, l.Done = true, true }), IssueEffect{Close: true}},
		{"no longer there", agreed, IssueFinding{Was: 1, Lost: true}, link(func(l *IssueLink) { l.Lost = true }), IssueEffect{}},
		{"there again, with the task completed meanwhile", link(func(l *IssueLink) { l.Lost, l.Done = true, true }), issue(same), link(func(l *IssueLink) { l.Done = true }), IssueEffect{}},
		{"in another repository", agreed, IssueFinding{Was: 1, Issue: Issue{ID: 2, Repo: "ada/notes", Number: 3, Title: "Fix it", Assigned: true}},
			link(func(l *IssueLink) { l.IssueID, l.Repo, l.Number = 2, "ada/notes", 3 }), IssueEffect{}},
		{"the task is gone", link(func(l *IssueLink) { l.Alive = false }), issue(closed), link(func(l *IssueLink) { l.Alive = false }), IssueEffect{}},
	}
	for _, c := range cases {
		got, do := c.link.Settle(c.found)
		if got != c.want || do != c.do {
			t.Errorf("%s: %+v %+v, want %+v %+v", c.name, got, do, c.want, c.do)
		}
		// Told once, the same thing has nothing more to say.
		if !c.found.Lost && c.want.Alive && !c.do.Release && !got.Settled(c.found.Issue) {
			t.Errorf("%s: not settled", c.name)
		}
	}
	for name, c := range map[string]struct {
		link IssueLink
		want bool
	}{
		"as agreed":      {agreed, false},
		"completed here": {link(func(l *IssueLink) { l.Done = true }), true},
		"reopened here":  {link(func(l *IssueLink) { l.Closed = true }), true},
		"refused":        {link(func(l *IssueLink) { l.Done, l.Refused = true, true }), false},
		"lost":           {link(func(l *IssueLink) { l.Done, l.Lost = true, true }), false},
		"deleted here":   {link(func(l *IssueLink) { l.Closed, l.Alive = true, false }), false},
	} {
		if got := c.link.Ahead(); got != c.want {
			t.Errorf("%s: Ahead = %v", name, got)
		}
	}
}

func TestIssueTitle(t *testing.T) {
	for title, want := range map[string]string{
		" Fix\tthe\r\nengine ":     "Fix the engine",
		"":                         "ada/engine",
		"\u0000":                   "ada/engine",
		strings.Repeat("é", 500):   strings.Repeat("é", 500),
		strings.Repeat("é", 501):   strings.Repeat("é", 499) + "…",
		"broken \xff bytes":        "broken bytes",
		"line\u2028separator here": "line separator here",
	} {
		got := IssueTitle(Issue{Title: title, Repo: "ada/engine"})
		if got != want {
			t.Errorf("IssueTitle(%q) = %q, want %q", title, got, want)
		}
		if fault := (TaskChange{Title: Value(got)}).Fault(true); fault != "" {
			t.Errorf("a task can't have the title %q", got)
		}
	}
}

// A closed issue does not come back on the next date of its task's rule.
func TestCloseTask(t *testing.T) {
	weekly := TaskChange{Title: Value("Water"), Due: Value(day("2026-11-02")), Recurrence: Value(Recurrence{Unit: RepeatWeek, Interval: 1})}
	for _, c := range []TaskChange{weekly, {Title: Value("Once")}} {
		closed := ReadTask(CloseTask(NewTaskData(c, day("2026-11-02")), day("2026-11-02")))
		if !closed.Done || closed.Recurrence != nil || !closed.Due.Equal(c.Due.V) {
			t.Errorf("closed as %+v", closed)
		}
	}
}
