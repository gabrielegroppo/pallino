package httpapi

import (
	"strings"
	"time"
	"unicode/utf8"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// The contract of Rambler (docs/API.md, "Rambler"): the account's AI key, and the tasks an API key gets back for a
// text.

type aiKeyRequest struct {
	// Service is "google" or "mistral".
	Service  string `json:"service"`
	Key      string `json:"key"`
	Password string `json:"password"`
}

// aiKeyDTO is all that is ever shown of an AI key.
type aiKeyDTO struct {
	Service string `json:"service"`
	// Ending is its last four characters.
	Ending    string    `json:"ending"`
	UpdatedAt time.Time `json:"updated_at"`
}

func aiKeyFrom(k cloud.AIKey) aiKeyDTO {
	return aiKeyDTO{Service: string(k.Service), Ending: k.Ending, UpdatedAt: k.UpdatedAt.UTC()}
}

type ramblerRequest struct {
	Text string `json:"text"`
	// Timezone is the IANA name of the zone the text's days and hours are in.
	Timezone string `json:"timezone"`
	// At is when it was written; now when it is missing.
	At      *time.Time `json:"at"`
	SpaceID *string    `json:"space_id"`
}

// text is the request in the domain's types, or the InvalidField that is wrong with it.
func (in ramblerRequest) text(now time.Time) (cloud.RamblerText, error) {
	q := cloud.RamblerText{Text: strings.TrimSpace(in.Text), At: now}
	if q.Text == "" || utf8.RuneCountInString(q.Text) > cloud.MaxRamblerChars {
		return q, cloud.InvalidField{Field: "text"}
	}
	// "" and "Local" are zones for Go, and no one's.
	zone, err := time.LoadLocation(in.Timezone)
	if err != nil || in.Timezone == "" || in.Timezone == "Local" {
		return q, cloud.InvalidField{Field: "timezone"}
	}
	if in.At != nil {
		// A minute is for a clock that runs ahead of the server's.
		if in.At.After(now.Add(time.Minute)) || in.At.Before(now.Add(-cloud.MaxRamblerAge)) {
			return q, cloud.InvalidField{Field: "at"}
		}
		q.At = *in.At
	}
	q.At = q.At.In(zone)
	if in.SpaceID != nil {
		if !uuidPattern.MatchString(*in.SpaceID) {
			return q, cloud.InvalidField{Field: "space_id"}
		}
		q.SpaceID = strings.ToLower(*in.SpaceID)
	}
	return q, nil
}

type ramblerDTO struct {
	Tasks []proposalDTO `json:"tasks"`
}

// proposalDTO is a task Rambler read. Task is the body of POST /v1/agent/spaces/{space}/tasks.
type proposalDTO struct {
	// SpaceID is null when the text does not say which of several spaces: whoever asked decides.
	SpaceID *string `json:"space_id"`
	// Parent is the position in the list of the task this is a subtask of.
	Parent   *int            `json:"parent"`
	Evidence string          `json:"evidence"`
	Task     proposedTaskDTO `json:"task"`
}

// proposedTaskDTO is agentTaskFields with only what the text says: a field it does not name is left out.
type proposedTaskDTO struct {
	Title           string              `json:"title"`
	Desc            string              `json:"desc,omitempty"`
	Due             string              `json:"due,omitempty"`
	Time            string              `json:"time,omitempty"`
	Deadline        string              `json:"deadline,omitempty"`
	DeadlineTime    string              `json:"deadline_time,omitempty"`
	Prio            int                 `json:"prio,omitempty"`
	DurationMinutes int                 `json:"duration_minutes,omitempty"`
	Who             string              `json:"who,omitempty"`
	Location        string              `json:"location,omitempty"`
	Reminders       []agentReminderDTO  `json:"reminders,omitempty"`
	Recurrence      *agentRecurrenceDTO `json:"recurrence,omitempty"`
	ProjectID       string              `json:"project_id,omitempty"`
}

func ramblerFrom(tasks []cloud.ProposedTask) ramblerDTO {
	out := ramblerDTO{Tasks: make([]proposalDTO, len(tasks))}
	for i, p := range tasks {
		out.Tasks[i] = proposalDTO{SpaceID: optionalID(p.SpaceID), Evidence: p.Evidence, Task: proposedFrom(p.Task)}
		if p.Parent >= 0 {
			out.Tasks[i].Parent = &p.Parent
		}
	}
	return out
}

func proposedFrom(c cloud.TaskChange) proposedTaskDTO {
	out := proposedTaskDTO{
		Title: c.Title.V, Desc: c.Desc.V, Time: c.Time.V, DeadlineTime: c.DeadlineTime.V, Prio: c.Prio.V, DurationMinutes: c.DurationMinutes.V,
		Who: c.Who.V, Location: c.Location.V, Reminders: remindersFrom(c.Reminders.V), ProjectID: c.ProjectID.V,
	}
	if c.Due.Set {
		out.Due = cloud.FormatDay(c.Due.V)
	}
	if c.Deadline.Set {
		out.Deadline = cloud.FormatDay(c.Deadline.V)
	}
	if c.Recurrence.Set {
		out.Recurrence = recurrenceFrom(c.Recurrence.V)
	}
	return out
}
