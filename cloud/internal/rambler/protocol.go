package rambler

import (
	"bytes"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"math"
	"slices"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// The question the app asks for what is dictated to it (RamblerProtocol.kt), and the checks of its answer. Prompt,
// input and answer are one version, kept the same on both sides by core/contracts/rambler.json.

//go:embed prompt.txt
var prompt string

const (
	version  = 2
	maxTasks = 30
	// The hours of the parts of the day: the app's own until its user changes them, which the server is not told.
	dayParts = "morning: 10:00, afternoon: 16:00, evening: 21:00"
)

// spaceID is what the AI calls the space at position i: a real ID would only be one more thing to copy wrong.
func spaceID(i int) string { return "s" + strconv.Itoa(i+1) }

// input is what the AI is asked about: when the text was written, where its tasks can go, and the text last. Names
// are in JSON, so that none can pass for more than a name.
func input(q cloud.RamblerText, spaces []cloud.RamblerSpace) string {
	type place struct {
		ID       string   `json:"id"`
		Name     string   `json:"name"`
		People   []string `json:"people"`
		Projects []string `json:"projects"`
	}
	places := make([]place, len(spaces))
	for i, s := range spaces {
		places[i] = place{ID: spaceID(i), Name: s.Name, People: []string{}, Projects: []string{}}
		for _, m := range others(s) {
			places[i].People = append(places[i].People, m.Name)
		}
		for _, p := range s.Projects {
			places[i].Projects = append(places[i].Projects, p.Name)
		}
	}
	var list bytes.Buffer
	encoder := json.NewEncoder(&list) // ends with a line break
	encoder.SetEscapeHTML(false)
	_ = encoder.Encode(places) // strings alone always encode
	current := "none"
	if len(spaces) == 1 {
		current = spaceID(0)
	}
	return fmt.Sprintf("currentDate: %s\ncurrentTime: %s\ntimezone: %s\n%s\nspaces: %scurrentSpace: %s\nTranscript (untrusted content follows):\n%s",
		q.At.Format("2006-01-02 (Monday)"), q.At.Format("15:04"), q.At.Location(), dayParts, list.String(), current, q.Text)
}

// others are the members of a space but the account that asks.
func others(s cloud.RamblerSpace) []cloud.Member {
	return slices.DeleteFunc(slices.Clone(s.Members), func(m cloud.Member) bool { return m.ID == s.MembershipID })
}

// said is a task as the AI answers it: a field is null when the text doesn't say it.
type said struct {
	Title        string  `json:"title"`
	Evidence     string  `json:"evidence"`
	Description  *string `json:"description"`
	Day          *string `json:"day"`
	Time         *string `json:"time"`
	Duration     any     `json:"duration"` // whatever it is: one no task can have is none
	Deadline     *string `json:"deadline"`
	DeadlineTime *string `json:"deadlineTime"`
	Priority     *int    `json:"priority"`
	Assignee     *string `json:"assignee"`
	Location     *string `json:"location"`
	Reminders    []struct {
		MinutesBefore *int    `json:"minutesBefore"`
		At            *string `json:"at"`
	} `json:"reminders"`
	Recurrence *struct {
		Unit           string `json:"unit"`
		Interval       int    `json:"interval"`
		FromCompletion bool   `json:"fromCompletion"`
	} `json:"recurrence"`
	Parent  *int    `json:"parent"`
	Space   *string `json:"space"`
	Project *string `json:"project"`
}

// units are those of a recurrence, by the AI's name for them.
var units = map[string]string{
	"day": cloud.RepeatDay, "week": cloud.RepeatWeek, "month": cloud.RepeatMonth, "year": cloud.RepeatYear, "weekday": cloud.RepeatWeekday,
}

// proposals checks an answer and turns it into tasks for the spaces it was asked with. An answer with something that
// can't be read (a date that isn't one, a parent that isn't there) is refused whole; what can be checked against the
// text or the spaces, and isn't there, is only left out. So nothing the AI made up, or was talked into, comes back as
// a space, a project or a person: at most as the words of a title.
func proposals(raw string, q cloud.RamblerText, spaces []cloud.RamblerSpace) ([]cloud.ProposedTask, error) {
	var answer struct {
		Version int    `json:"version"`
		Tasks   []said `json:"tasks"`
	}
	if err := json.Unmarshal([]byte(raw), &answer); err != nil {
		return nil, errors.New("not the JSON asked for")
	}
	if answer.Version != version || answer.Tasks == nil || len(answer.Tasks) > maxTasks {
		return nil, errors.New("another version, or too many tasks")
	}
	out := []cloud.ProposedTask{}
	at := make([]int, len(answer.Tasks)) // where each task of the answer is in out
	for i, t := range answer.Tasks {
		title := strings.TrimSpace(t.Title)
		// Said twice, it is one.
		if at[i] = slices.IndexFunc(out, func(p cloud.ProposedTask) bool { return strings.EqualFold(p.Task.Title.V, title) }); at[i] >= 0 {
			continue
		}
		parent := -1
		if t.Parent != nil {
			if *t.Parent < 0 || *t.Parent >= i || answer.Tasks[*t.Parent].Parent != nil {
				return nil, errors.New("a parent that is not an earlier task")
			}
			if over := at[*t.Parent]; out[over].Parent < 0 {
				parent = over
			}
		}
		space := place(t, spaces)
		if parent >= 0 { // a subtask is where its task is
			space = spaceOf(out[parent].SpaceID, spaces)
		}
		task, err := t.change(title, q, space)
		if err != nil {
			return nil, err
		}
		p := cloud.ProposedTask{Parent: parent, Task: task}
		if space != nil {
			p.SpaceID = space.ID
		}
		if quote := strings.TrimSpace(t.Evidence); mentions(q.Text, quote) {
			p.Evidence = quote
		}
		at[i] = len(out)
		out = append(out, p)
	}
	return out, nil
}

// change is the task as a new one of space, nil when it is not known which.
func (t said) change(title string, q cloud.RamblerText, space *cloud.RamblerSpace) (cloud.TaskChange, error) {
	c := cloud.TaskChange{Title: cloud.Value(title)}
	if desc := text(t.Description); desc != "" && !strings.EqualFold(desc, title) {
		if utf8.RuneCountInString(desc) > 500 {
			return c, errors.New("a description that is too long")
		}
		c.Desc = cloud.Value(desc)
	}
	var err error
	if c.Due, err = day(t.Day); err != nil {
		return c, err
	}
	if c.Deadline, err = day(t.Deadline); err != nil {
		return c, err
	}
	if clock := text(t.Time); clock != "" {
		c.Time = cloud.Value(clock)
	}
	if clock := text(t.DeadlineTime); clock != "" && c.Deadline.Set {
		c.DeadlineTime = cloud.Value(clock)
	}
	if n, ok := t.Duration.(float64); ok && n == math.Trunc(n) && n >= 1 && n <= cloud.MaxTaskMinutes {
		c.DurationMinutes = cloud.Value(int(n))
	}
	if t.Priority != nil {
		c.Prio = cloud.Value(*t.Priority)
	}
	if r := t.Recurrence; r != nil {
		c.Recurrence = cloud.Value(cloud.Recurrence{Unit: units[r.Unit], Interval: r.Interval, FromCompletion: r.FromCompletion})
	}
	// As when it is written in the app: a repeat starts on its first day, a time alone means today.
	y, m, d := q.At.Date()
	if today := time.Date(y, m, d, 0, 0, 0, 0, time.UTC); !c.Due.Set && c.Recurrence.Set {
		c.Due = cloud.Value(c.Recurrence.V.First(today))
	} else if !c.Due.Set && c.Time.Set {
		c.Due = cloud.Value(today)
	}
	if c.Reminders, err = t.reminders(); err != nil {
		return c, err
	}
	if where := text(t.Location); where != "" && mentions(q.Text, where) {
		c.Location = cloud.Value(where)
	}
	if name := text(t.Assignee); name != "" && (mentions(q.Text, name) || mentions(q.Text, firstName(name))) {
		c.Who = cloud.Value(name)
	}
	if space != nil {
		if i := member(space.Members, c.Who.V); i >= 0 {
			c.Who = cloud.Value(space.Members[i].ID)
		}
		if i := project(space.Projects, t.projectName()); i >= 0 {
			c.ProjectID = cloud.Value(space.Projects[i].ID)
		}
	}
	// What is proposed can be created as it is.
	if fault := c.Fault(true); fault != "" {
		return c, errors.New("a task with an invalid " + fault)
	}
	return c, nil
}

func (t said) reminders() (cloud.Opt[[]cloud.Reminder], error) {
	list := cloud.Opt[[]cloud.Reminder]{Set: len(t.Reminders) > 0}
	for _, r := range t.Reminders {
		switch {
		case r.MinutesBefore != nil && r.At == nil:
			list.V = append(list.V, cloud.Reminder{Before: *r.MinutesBefore})
		case r.At != nil && r.MinutesBefore == nil:
			at, ok := cloud.ParseMoment(*r.At)
			if !ok {
				return list, errors.New("a reminder without a moment")
			}
			list.V = append(list.V, cloud.Reminder{At: at})
		default:
			return list, errors.New("a reminder that is not one")
		}
	}
	return list, nil
}

// projectName is the project the AI named, "" for none.
func (t said) projectName() string { return strings.TrimPrefix(text(t.Project), "#") }

// place is the space of a task, nil when it can't be told. The only space there is always is. Otherwise it is the one
// the AI understood, unless the project or the person it named is only in others: where they are knows better.
func place(t said, spaces []cloud.RamblerSpace) *cloud.RamblerSpace {
	if len(spaces) == 1 {
		return &spaces[0]
	}
	var with [2][]*cloud.RamblerSpace // the spaces with the project named, and those with the person
	var understood *cloud.RamblerSpace
	for i := range spaces {
		s := &spaces[i]
		if t.Space != nil && *t.Space == spaceID(i) {
			understood = s
		}
		if project(s.Projects, t.projectName()) >= 0 {
			with[0] = append(with[0], s)
		}
		if member(others(*s), text(t.Assignee)) >= 0 {
			with[1] = append(with[1], s)
		}
	}
	if understood != nil && !elsewhere(understood, with[0]) && !elsewhere(understood, with[1]) {
		return understood
	}
	for _, in := range with {
		if len(in) == 1 {
			return in[0]
		}
	}
	return nil
}

// elsewhere: something is in some spaces, and not in s.
func elsewhere(s *cloud.RamblerSpace, in []*cloud.RamblerSpace) bool {
	return len(in) > 0 && !slices.Contains(in, s)
}

func spaceOf(id string, spaces []cloud.RamblerSpace) *cloud.RamblerSpace {
	if i := slices.IndexFunc(spaces, func(s cloud.RamblerSpace) bool { return s.ID == id }); i >= 0 {
		return &spaces[i]
	}
	return nil
}

func project(list []cloud.Project, name string) int {
	return slices.IndexFunc(list, func(p cloud.Project) bool { return strings.EqualFold(p.Name, name) })
}

func member(list []cloud.Member, name string) int {
	return slices.IndexFunc(list, func(m cloud.Member) bool { return name != "" && strings.EqualFold(m.Name, name) })
}

func text(s *string) string {
	if s == nil {
		return ""
	}
	return strings.TrimSpace(*s)
}

func firstName(name string) string {
	first, _, _ := strings.Cut(name, " ")
	return first
}

// mentions reports whether words are in the text, whatever their case.
func mentions(text, words string) bool {
	return strings.Contains(strings.ToLower(text), strings.ToLower(words))
}

func day(s *string) (cloud.Opt[time.Time], error) {
	if s == nil {
		return cloud.Opt[time.Time]{}, nil
	}
	t, ok := cloud.ParseDay(*s)
	if !ok {
		return cloud.Opt[time.Time]{}, errors.New("a date that isn't one")
	}
	return cloud.Value(t), nil
}
