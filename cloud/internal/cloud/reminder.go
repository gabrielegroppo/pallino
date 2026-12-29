package cloud

import (
	"strconv"
	"strings"
	"time"
)

// Reminder is when the app reminds of a task (the app's Reminder.kt): at a moment, or some minutes before the task.
type Reminder struct {
	// At is a moment on the user's clock, to the minute: its zone means nothing. Zero for a relative reminder.
	At time.Time
	// Before is how many minutes before the task's own time (the morning, for a task with a day and no time): 0 is at
	// that time. It moves with the task, and is only read when At is zero.
	Before int
}

const (
	// MaxTaskReminders is how many reminders a key may give a task.
	MaxTaskReminders = 20
	// MaxReminderMinutes is how long before the task a key may set one: a year.
	MaxReminderMinutes = 365 * 24 * 60
)

// momentLayout is how DATA.md writes a moment: the user's clock, without a zone.
const momentLayout = "2006-01-02T15:04"

// ParseMoment reads a moment as DATA.md writes it, YYYY-MM-DDTHH:MM.
func ParseMoment(s string) (time.Time, bool) {
	t, err := time.Parse(momentLayout, s)
	return t, err == nil && !t.IsZero()
}

// FormatMoment writes a moment as DATA.md does.
func FormatMoment(t time.Time) string { return t.Format(momentLayout) }

// String is the reminder as data keeps it: "at 2026-10-27T09:00", "before 30".
func (r Reminder) String() string {
	if !r.At.IsZero() {
		return "at " + FormatMoment(r.At)
	}
	return "before " + strconv.Itoa(r.Before)
}

// parseReminder reads a reminder of data; ok is false for one the app would not read.
func parseReminder(s string) (r Reminder, ok bool) {
	kind, value, _ := strings.Cut(strings.TrimSpace(s), " ")
	switch kind {
	case "at":
		t, ok := ParseMoment(value)
		return Reminder{At: t}, ok
	case "before":
		n, err := strconv.ParseUint(value, 10, 31)
		return Reminder{Before: int(n)}, err == nil
	}
	return Reminder{}, false
}

// reminders are those of data the app reads.
func (f fields) reminders() []Reminder {
	out := []Reminder{}
	for _, s := range f.strs("reminders") {
		if r, ok := parseReminder(s); ok {
			out = append(out, r)
		}
	}
	return out
}

func (f fields) setReminders(list []Reminder) {
	out := make([]string, len(list))
	for i, r := range list {
		out[i] = r.String()
	}
	f.set("reminders", out)
}

// relativeReminders keeps the reminders that follow the task's date: those set at a moment belong to the occurrence
// that is over.
func relativeReminders(list []Reminder) []Reminder {
	out := []Reminder{}
	for _, r := range list {
		if r.At.IsZero() {
			out = append(out, r)
		}
	}
	return out
}

// remindersFault: more than MaxTaskReminders, or a relative one that is negative or longer than MaxReminderMinutes.
func remindersFault(list []Reminder) bool {
	if len(list) > MaxTaskReminders {
		return true
	}
	for _, r := range list {
		if r.At.IsZero() && (r.Before < 0 || r.Before > MaxReminderMinutes) {
			return true
		}
	}
	return false
}
