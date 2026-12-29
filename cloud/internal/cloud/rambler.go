package cloud

import "time"

// Rambler reads the tasks in a text with the AI of the account, and proposes them without keeping anything
// (docs/API.md, "Rambler"). What the AI is told is RamblerContext: never more than the key that asks could read.

// AIService is a service that answers with an account's own key.
type AIService string

const (
	AIGoogle  AIService = "google"
	AIMistral AIService = "mistral"
)

// Known reports whether the server speaks to the service.
func (s AIService) Known() bool { return s == AIGoogle || s == AIMistral }

// AIKey is an account's key for an AI service as its account sees it. The key itself is never shown again: Ending
// is what tells one from another.
type AIKey struct {
	Service   AIService
	Ending    string
	UpdatedAt time.Time
}

// SealedAIKey is an AIKey as the store keeps it: Sealed opens only with the server's secret.
type SealedAIKey struct {
	AIKey
	Sealed []byte
}

// RamblerText is what a key asks Rambler to read.
type RamblerText struct {
	Text string
	// At is when it was written, on the clock of who wrote it: its location is their time zone.
	At time.Time
	// SpaceID is the space every task goes to; empty to let the text say.
	SpaceID string
}

// Limits of a RamblerText.
const (
	// MaxRamblerChars is how long a text may be, in Unicode code points.
	MaxRamblerChars = 8000
	// MaxRamblerAge is how long ago it may have been written.
	MaxRamblerAge = 7 * 24 * time.Hour
)

// RamblerContext is what Rambler works with for one request of a key.
type RamblerContext struct {
	UserID string
	Key    SealedAIKey
	Spaces []RamblerSpace
}

// RamblerSpace is a space where the key may create tasks. Projects are empty when the key may not read them.
type RamblerSpace struct {
	ID, Name string
	// MembershipID is the account's own, one of Members.
	MembershipID string
	Members      []Member
	Projects     []Project
}

// ProposedTask is a task Rambler read in a text.
type ProposedTask struct {
	// SpaceID is empty when the key reaches several spaces and the text does not say which.
	SpaceID string
	// Parent is the position of the task this is a subtask of, always an earlier one of the same space; -1 for none.
	Parent int
	// Evidence is the words of the text it comes from; empty when the AI did not copy them.
	Evidence string
	// Task has only what the text says, and is valid as it is for a new task of the space.
	Task TaskChange
}

// RamblerSpaces are the IDs of the spaces Rambler may be told about for this key: those where it may create a task,
// or only space when it is not empty. ErrForbidden for a key without Rambler, or with nowhere to put a task;
// otherwise what Check answers for space.
func (k KeyAccess) RamblerSpaces(space string) (map[string]bool, error) {
	if !k.Rambler {
		return nil, ErrForbidden
	}
	if space != "" {
		return map[string]bool{space: true}, k.Check(space, KindTask, KeyCreate)
	}
	out := map[string]bool{}
	for id := range k.Spaces {
		if k.Allows(id, KindTask, KeyCreate) {
			out[id] = true
		}
	}
	if len(out) == 0 {
		return nil, ErrForbidden
	}
	return out, nil
}
