package agent

import (
	"fmt"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

// modelController is implemented by the provider manager; it lets the agent answer questions
// about the active model, and switch it, without spending any tokens.
type modelController interface {
	Status() []providers.ModelStatus
	Next() (providers.ModelStatus, error)
}

type modelIntent int

const (
	intentNone modelIntent = iota
	intentWhich
	intentSwitch
)

var (
	whichPhrases = []string{
		"which model", "what model", "active model", "current model", "model are you", "model you use", "model you are using",
		"which llm", "what llm", "which ai are you", "what ai model",
		"איזה מודל", "מה המודל", "באיזה מודל",
	}
	switchPhrases = []string{
		"switch model", "change model", "next model", "swap model", "switch the model", "change the model", "use another model", "use a different model",
		"החלף מודל", "תחליף מודל", "מודל הבא",
	}
)

// detectModelIntent recognises short, direct requests only, so normal conversation that merely mentions
// models is left to the LLM.
func detectModelIntent(text string) modelIntent {
	t := strings.ToLower(strings.TrimSpace(text))
	t = strings.Trim(t, "?!.,\"' ")
	if t == "" || len(strings.Fields(t)) > 9 {
		return intentNone
	}
	for _, p := range switchPhrases {
		if strings.Contains(t, p) {
			return intentSwitch
		}
	}
	for _, p := range whichPhrases {
		if strings.Contains(t, p) {
			return intentWhich
		}
	}
	return intentNone
}

func describeModel(s providers.ModelStatus) string {
	if s.Name != "" && s.Name != s.Model {
		return fmt.Sprintf("%s (%s)", s.Name, s.Model)
	}
	return s.Model
}

// modelReply answers a model question or switches the model. ok is false when the message is not about models.
func modelReply(mc modelController, text string) (string, bool) {
	if mc == nil {
		return "", false
	}
	switch detectModelIntent(text) {
	case intentWhich:
		var active string
		others := []string{}
		for _, s := range mc.Status() {
			if s.Active {
				active = describeModel(s)
			} else {
				others = append(others, describeModel(s))
			}
		}
		if active == "" {
			return "", false
		}
		if len(others) == 0 {
			return "Active model: " + active + ". It is the only saved model.", true
		}
		return "Active model: " + active + ". Also saved: " + strings.Join(others, ", ") + ".", true
	case intentSwitch:
		if len(mc.Status()) < 2 {
			return "Only one model is saved, so there is nothing to switch to. Add another in Models.", true
		}
		s, err := mc.Next()
		if err != nil {
			return "Could not switch model: " + err.Error(), true
		}
		return "Switched to " + describeModel(s) + ".", true
	}
	return "", false
}
