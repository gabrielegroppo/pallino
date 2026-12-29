package rambler

import (
	"encoding/json"
	"os"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

var (
	casa = cloud.RamblerSpace{ID: "casa", Name: "Casa", MembershipID: "me-casa", Members: people("me-casa", "Gabriele"), Projects: projects("Bollette")}
	uni  = cloud.RamblerSpace{ID: "uni", Name: "Università", MembershipID: "me-uni", Members: people("me-uni", "Gabriele"), Projects: projects("Tesi", "Analisi 2")}
	band = cloud.RamblerSpace{ID: "band", Name: "Band", MembershipID: "me-band", Members: people("me-band", "Gabriele", "marco", "Marco Bianchi")}
	all  = []cloud.RamblerSpace{casa, uni, band}
)

func people(idsAndNames ...string) []cloud.Member {
	var out []cloud.Member
	for i := 0; i < len(idsAndNames); i += 2 {
		out = append(out, cloud.Member{ID: idsAndNames[i], Name: idsAndNames[i+1]})
	}
	return out
}

func projects(names ...string) []cloud.Project {
	var out []cloud.Project
	for _, n := range names {
		out = append(out, cloud.Project{ID: "id of " + n, Name: n})
	}
	return out
}

// written is a text of Sunday 4 January 2026, 09:30 in Rome.
func written(t *testing.T, text string) cloud.RamblerText {
	t.Helper()
	rome, err := time.LoadLocation("Europe/Rome")
	if err != nil {
		t.Fatal(err)
	}
	return cloud.RamblerText{Text: text, At: time.Date(2026, 1, 4, 9, 30, 0, 0, rome)}
}

type fields map[string]any

// answer is what an AI says for these tasks: each has the fields given, and null for the rest.
func answer(t *testing.T, tasks ...fields) string {
	t.Helper()
	list := []fields{}
	for _, given := range tasks {
		full := fields{"title": "Una cosa", "evidence": "", "reminders": []any{}}
		for _, name := range []string{"description", "day", "time", "duration", "deadline", "deadlineTime", "priority", "assignee", "location", "recurrence", "parent", "space", "project"} {
			full[name] = nil
		}
		for name, v := range given {
			full[name] = v
		}
		list = append(list, full)
	}
	b, err := json.Marshal(map[string]any{"version": 2, "tasks": list})
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func one(t *testing.T, text string, spaces []cloud.RamblerSpace, given fields) cloud.ProposedTask {
	t.Helper()
	got, err := proposals(answer(t, given), written(t, text), spaces)
	if err != nil || len(got) != 1 {
		t.Fatalf("%v: %+v, %v", given, got, err)
	}
	return got[0]
}

// The prompt and the question are the app's, word for word: core/contracts/rambler.json is what both have to do.
func TestContract(t *testing.T) {
	b, err := os.ReadFile("../../../core/contracts/rambler.json")
	if err != nil {
		t.Fatal(err)
	}
	var contract struct {
		Version int
		Prompt  []string
		Input   struct {
			Now, Timezone, Text string
			Spaces              []struct {
				Name             string
				People, Projects []string
			}
			Lines []string
		}
	}
	if err = json.Unmarshal(b, &contract); err != nil {
		t.Fatal(err)
	}
	if contract.Version != version || strings.Join(contract.Prompt, "\n") != prompt {
		t.Error("prompt.txt is not the contract's prompt")
	}
	zone, err := time.LoadLocation(contract.Input.Timezone)
	if err != nil {
		t.Fatal(err)
	}
	at, err := time.ParseInLocation("2006-01-02T15:04", contract.Input.Now, zone)
	if err != nil {
		t.Fatal(err)
	}
	var spaces []cloud.RamblerSpace
	for _, s := range contract.Input.Spaces {
		space := cloud.RamblerSpace{Name: s.Name, MembershipID: "me", Members: people("me", "Gabriele"), Projects: projects(s.Projects...)}
		for _, name := range s.People {
			space.Members = append(space.Members, cloud.Member{ID: name, Name: name})
		}
		spaces = append(spaces, space)
	}
	got := strings.Split(input(cloud.RamblerText{Text: contract.Input.Text, At: at}, spaces), "\n")
	if !reflect.DeepEqual(got, contract.Input.Lines) {
		t.Errorf("asked\n%s\nwant\n%s", strings.Join(got, "\n"), strings.Join(contract.Input.Lines, "\n"))
	}
}

// The example in the prompt is an answer this accepts, and it means what the prompt says.
func TestExampleOfThePrompt(t *testing.T) {
	_, example, _ := strings.Cut(prompt, "currentSpace: none): ")
	text, rest, _ := strings.Cut(example, "\nExample output: ")
	raw, _, _ := strings.Cut(rest, "\n")
	got, err := proposals(raw, written(t, text), all)
	if err != nil || len(got) != 5 {
		t.Fatalf("%+v, %v", got, err)
	}
	for i, want := range []struct{ space, project, who, due, deadline string }{
		{"uni", "id of Tesi", "", "2026-01-05", ""},
		{"casa", "id of Bollette", "", "", "2026-01-08"},
		{"band", "", "marco", "2026-01-04", ""},
		{"", "", "", "", ""},
		{"uni", "id of Analisi 2", "", "2026-01-04", ""},
	} {
		p := got[i]
		dayOf := func(o cloud.Opt[time.Time]) string {
			if !o.Set {
				return ""
			}
			return cloud.FormatDay(o.V)
		}
		if p.SpaceID != want.space || p.Task.ProjectID.V != want.project || p.Task.Who.V != want.who || dayOf(p.Task.Due) != want.due || dayOf(p.Task.Deadline) != want.deadline || p.Evidence == "" || p.Parent != -1 {
			t.Errorf("task %d: %+v, want %+v", i, p, want)
		}
	}
	if last := got[4].Task; last.Time.V != "16:00" || last.DurationMinutes.V != 120 {
		t.Errorf("the hours: %+v", last)
	}
}

// Where a task goes: the space the AI understood, unless what it named is only elsewhere; never one that isn't there.
func TestPlace(t *testing.T) {
	events := []cloud.RamblerSpace{casa, uni, band}
	events[1].Projects, events[2].Projects = projects("Eventi"), projects("eventi")
	for name, tc := range map[string]struct {
		spaces         []cloud.RamblerSpace
		given          fields
		space, project string
	}{
		"understood":                       {all, fields{"space": "s2", "project": "Tesi"}, "uni", "id of Tesi"},
		"the project's case":               {all, fields{"space": "s2", "project": "#tesi"}, "uni", "id of Tesi"},
		"not said":                         {all, fields{}, "", ""},
		"a space that isn't there":         {all, fields{"space": "s9"}, "", ""},
		"a space by its name":              {all, fields{"space": "Università"}, "", ""},
		"a project that isn't there":       {all, fields{"space": "s2", "project": "Dottorato"}, "uni", ""},
		"the project is elsewhere":         {all, fields{"space": "s2", "project": "Bollette"}, "casa", "id of Bollette"},
		"only the project is said":         {all, fields{"project": "Bollette"}, "casa", "id of Bollette"},
		"the person is elsewhere":          {all, fields{"space": "s1", "assignee": "Marco Bianchi"}, "band", ""},
		"a project of two, one understood": {events, fields{"space": "s3", "project": "Eventi"}, "band", "id of eventi"},
		"a project of two":                 {events, fields{"project": "Eventi"}, "", ""},
		"a project of two, the person":     {events, fields{"project": "Eventi", "assignee": "Marco Bianchi"}, "band", "id of eventi"},
		"the only space":                   {all[:1], fields{"space": "s2"}, "casa", ""},
	} {
		if p := one(t, "Marco manda gli inviti", tc.spaces, tc.given); p.SpaceID != tc.space || p.Task.ProjectID.V != tc.project {
			t.Errorf("%s: %q %q, want %q %q", name, p.SpaceID, p.Task.ProjectID.V, tc.space, tc.project)
		}
	}
}

// Each field, as a new task takes it; what the text doesn't say is not there.
func TestFields(t *testing.T) {
	const text = "ogni due settimane riunione con Marco in sede, poi Gabriele chiama Anna"
	for name, tc := range map[string]struct {
		given fields
		want  cloud.TaskChange
	}{
		"nothing more": {fields{}, cloud.TaskChange{}},
		"day, hour, length, priority": {fields{"day": "2026-01-05", "time": "15:00", "duration": 90, "priority": 1},
			cloud.TaskChange{Due: cloud.Value(date(5)), Time: cloud.Value("15:00"), DurationMinutes: cloud.Value(90), Prio: cloud.Value(1)}},
		"an hour alone is today": {fields{"time": "15:00"}, cloud.TaskChange{Due: cloud.Value(date(4)), Time: cloud.Value("15:00")}},
		"a deadline and its hour": {fields{"deadline": "2026-01-09", "deadlineTime": "12:00"},
			cloud.TaskChange{Deadline: cloud.Value(date(9)), DeadlineTime: cloud.Value("12:00")}},
		"the hour of no deadline":      {fields{"deadlineTime": "12:00"}, cloud.TaskChange{}},
		"a length no task can have":    {fields{"duration": 5000}, cloud.TaskChange{}},
		"a length that isn't a number": {fields{"duration": "2h"}, cloud.TaskChange{}},
		"a repetition starts today": {fields{"recurrence": fields{"unit": "week", "interval": 2, "fromCompletion": false}},
			cloud.TaskChange{Due: cloud.Value(date(4)), Recurrence: cloud.Value(cloud.Recurrence{Unit: cloud.RepeatWeek, Interval: 2})}},
		"on weekdays, from Monday": {fields{"recurrence": fields{"unit": "weekday", "interval": 1, "fromCompletion": true}},
			cloud.TaskChange{Due: cloud.Value(date(5)), Recurrence: cloud.Value(cloud.Recurrence{Unit: cloud.RepeatWeekday, Interval: 1, FromCompletion: true})}},
		"reminders": {fields{"reminders": []fields{{"minutesBefore": 30, "at": nil}, {"minutesBefore": nil, "at": "2026-01-05T09:00"}}},
			cloud.TaskChange{Reminders: cloud.Value([]cloud.Reminder{{Before: 30}, {At: date(5).Add(9 * time.Hour)}})}},
		"a place in the text":              {fields{"location": "Sede"}, cloud.TaskChange{Location: cloud.Value("Sede")}},
		"a place that isn't":               {fields{"location": "Milano"}, cloud.TaskChange{}},
		"a member, by the first name":      {fields{"assignee": "Marco Bianchi"}, cloud.TaskChange{Who: cloud.Value("marco")}},
		"the one who asks":                 {fields{"assignee": "Gabriele"}, cloud.TaskChange{Who: cloud.Value("me-band")}},
		"someone who isn't a member":       {fields{"assignee": "Anna"}, cloud.TaskChange{Who: cloud.Value("Anna")}},
		"someone who isn't in the text":    {fields{"assignee": "Luca"}, cloud.TaskChange{}},
		"details":                          {fields{"description": " il preventivo "}, cloud.TaskChange{Desc: cloud.Value("il preventivo")}},
		"details that are the title again": {fields{"description": "una COSA"}, cloud.TaskChange{}},
	} {
		tc.want.Title = cloud.Value("Una cosa")
		got := one(t, text, []cloud.RamblerSpace{band}, tc.given).Task
		if !reflect.DeepEqual(got, tc.want) {
			t.Errorf("%s:\n%+v\nwant\n%+v", name, got, tc.want)
		}
	}
}

func date(d int) time.Time { return time.Date(2026, 1, d, 0, 0, 0, 0, time.UTC) }

// Today is where the text was written: at half past midnight in Rome it is still yesterday for the server.
func TestTodayIsTheWriters(t *testing.T) {
	q := written(t, "alle 8 palestra")
	q.At = q.At.Add(-9 * time.Hour)
	got, err := proposals(answer(t, fields{"time": "08:00"}), q, all)
	if err != nil || !got[0].Task.Due.V.Equal(date(4)) || !strings.Contains(input(q, all), "currentDate: 2026-01-04 (Sunday)\ncurrentTime: 00:30\n") {
		t.Errorf("%+v, %v", got, err)
	}
}

// A subtask follows a task said before it and is in its space; a task said twice is one.
func TestSubtasksAndRepetitions(t *testing.T) {
	got, err := proposals(answer(t,
		fields{"title": "Trasloco", "space": "s1"}, fields{"title": "trasloco"}, fields{"title": "Scatoloni", "parent": 1, "space": "s2", "project": "Tesi"},
		fields{"title": "Latte"}), written(t, "trasloco con gli scatoloni, poi latte"), all)
	if err != nil || len(got) != 3 || got[1].Parent != 0 || got[1].SpaceID != "casa" || got[1].Task.ProjectID.Set || got[2].Parent != -1 {
		t.Errorf("%+v, %v", got, err)
	}
}

// Words that aren't in the text are not a quote of it.
func TestEvidence(t *testing.T) {
	for quote, want := range map[string]string{"Comprare latte": "Comprare latte", "comprare vino": "", "": ""} {
		if p := one(t, "devo comprare latte", all, fields{"evidence": quote}); p.Evidence != want {
			t.Errorf("%q: %q, want %q", quote, p.Evidence, want)
		}
	}
}

// An answer that can't be trusted to be read right is refused, whole.
func TestAnswersRefused(t *testing.T) {
	q := written(t, "latte")
	for name, raw := range map[string]string{
		"not JSON":              "ecco le task",
		"fenced":                "```json\n" + answer(t) + "\n```",
		"another version":       strings.Replace(answer(t), `"version":2`, `"version":1`, 1),
		"no tasks":              `{"version":2}`,
		"too many":              answer(t, make([]fields, 31)...),
		"no title":              answer(t, fields{"title": " "}),
		"two lines of title":    answer(t, fields{"title": "a\nb"}),
		"a day that isn't one":  answer(t, fields{"day": "domani"}),
		"30 February":           answer(t, fields{"day": "2026-02-30"}),
		"an hour that isn't":    answer(t, fields{"time": "25:00"}),
		"its own parent":        answer(t, fields{"parent": 0}),
		"a parent of a parent":  answer(t, fields{"title": "a"}, fields{"title": "b", "parent": 0}, fields{"title": "c", "parent": 1}),
		"an unknown priority":   answer(t, fields{"priority": 9}),
		"an unknown repetition": answer(t, fields{"recurrence": fields{"unit": "hour", "interval": 1, "fromCompletion": false}}),
		"an empty reminder":     answer(t, fields{"reminders": []fields{{"minutesBefore": nil, "at": nil}}}),
		"a reminder of 3 years": answer(t, fields{"reminders": []fields{{"minutesBefore": 1576800, "at": nil}}}),
	} {
		if got, err := proposals(raw, q, all); err == nil {
			t.Errorf("%s: %+v", name, got)
		}
	}
	if got, err := proposals(answer(t), q, all); err != nil || got == nil || len(got) != 0 {
		t.Errorf("nothing to do: %+v, %v", got, err)
	}
}
