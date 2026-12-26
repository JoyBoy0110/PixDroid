package gateway

// The model list as a .md file: only its ```json block is read. Keys pass through here and are never logged.

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"reflect"
	"strings"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
	"github.com/JoyBoy0110/pixdroid/pkg/providers"
)

const maxModelFile = 256 << 10

type fileModel struct {
	ID      string `json:"id"`
	Enabled *bool  `json:"enabled"`
	Vision  *bool  `json:"vision"`
}

type fileProvider struct {
	ID        string      `json:"id"`
	Name      string      `json:"name"`
	APIKey    string      `json:"apiKey"`
	AccountID string      `json:"accountId,omitempty"`
	BaseURL   string      `json:"baseUrl"`
	KeyURL    string      `json:"keyUrl"`
	Note      string      `json:"note,omitempty"`
	Models    []fileModel `json:"models"`
}

type modelFile struct {
	Version   int            `json:"version"`
	Providers []fileProvider `json:"providers"`
}

type importReport struct {
	Added   []string `json:"added"`
	Updated []string `json:"updated"`
	Skipped []string `json:"skipped"`
}

func accountFromURL(baseURL string) string {
	_, rest, ok := strings.Cut(baseURL, "/accounts/")
	if !ok {
		return ""
	}
	id, _, _ := strings.Cut(rest, "/")
	return id
}

// exportModels writes the general and vision lists, one entry per service and key.
func exportModels(general, vision []config.ModelProfile, keys bool) (string, error) {
	out := modelFile{Version: 1, Providers: []fileProvider{}}
	group := map[[2]string]int{}
	count := map[string]int{}
	seen := map[string]int{} // provider entry + model id → position in that entry
	all := append([]config.ModelProfile(nil), general...)
	for _, p := range vision {
		p.Vision = true
		all = append(all, p)
	}
	for _, p := range all {
		id := config.ProviderID(p)
		key := p.APIKey
		if !keys {
			key = ""
		}
		i, ok := group[[2]string{id, key}]
		if !ok {
			count[id]++
			fp := fileProvider{ID: id, Name: p.ProviderName, APIKey: key, AccountID: p.AccountID, BaseURL: p.BaseURL, KeyURL: p.KeyURL, Note: p.Note}
			if s, known := config.ServiceByID(id); known {
				if fp.Name == "" {
					fp.Name = s.Name
				}
				if fp.KeyURL == "" {
					fp.KeyURL = s.KeyURL
				}
			}
			if fp.Name == "" {
				fp.Name = id
			}
			if fp.AccountID == "" {
				fp.AccountID = accountFromURL(p.BaseURL)
			}
			if n := count[id]; n > 1 {
				fp.ID = fmt.Sprintf("%s-%d", id, n)
			}
			i = len(out.Providers)
			group[[2]string{id, key}] = i
			out.Providers = append(out.Providers, fp)
		}
		enabled, sees := !p.Disabled, p.Vision
		m := fileModel{ID: config.ModelID(p.Model, p.BaseURL), Enabled: &enabled, Vision: &sees}
		k := fmt.Sprintf("%d\x00%s", i, m.ID)
		if j, dup := seen[k]; dup {
			if sees {
				out.Providers[i].Models[j].Vision = m.Vision
			}
			continue
		}
		seen[k] = len(out.Providers[i].Models)
		out.Providers[i].Models = append(out.Providers[i].Models, m)
	}
	data, err := json.MarshalIndent(out, "", "  ")
	if err != nil {
		return "", err
	}
	note := "API keys are included in plain text. Keep this file private."
	if !keys {
		note = "API keys are not included. Fill in apiKey before importing."
	}
	return "# PixDroid AI models\n\n" + note + "\n\n```json\n" + string(data) + "\n```\n", nil
}

var errBadFile = errors.New("this is not a PixDroid model list")

func parseModelFile(md string) (*modelFile, error) {
	_, rest, ok := strings.Cut(md, "```json")
	if !ok {
		return nil, errBadFile
	}
	block, _, ok := strings.Cut(rest, "```")
	if !ok {
		return nil, errBadFile
	}
	var f modelFile
	if json.Unmarshal([]byte(block), &f) != nil || f.Version != 1 || len(f.Providers) == 0 {
		return nil, errBadFile
	}
	for i := range f.Providers {
		p := &f.Providers[i]
		p.ID, p.APIKey, p.BaseURL, p.AccountID = strings.TrimSpace(p.ID), strings.TrimSpace(p.APIKey), strings.TrimSpace(p.BaseURL), strings.TrimSpace(p.AccountID)
		if p.ID == "" {
			return nil, errBadFile
		}
		for j := range p.Models {
			if p.Models[j].ID = strings.TrimSpace(p.Models[j].ID); p.Models[j].ID == "" {
				return nil, errBadFile
			}
		}
	}
	return &f, nil
}

// matchKey says whether two entries are the same service: the known name, else the address, else the id.
func matchKey(id, baseURL string) string {
	got := config.ProviderID(config.ModelProfile{BaseURL: baseURL, Provider: id})
	if s, ok := config.ServiceByID(got); ok {
		return s.ID
	}
	if baseURL != "" {
		return strings.ToLower(strings.TrimRight(baseURL, "/"))
	}
	return strings.ToLower(got)
}

// mergeModelFile returns the lists with the file merged in. Nothing is ever removed.
func mergeModelFile(f *modelFile, general, vision []config.ModelProfile) ([]config.ModelProfile, []config.ModelProfile, importReport) {
	rep := importReport{Added: []string{}, Updated: []string{}, Skipped: []string{}}
	g := append([]config.ModelProfile(nil), general...)
	v := append([]config.ModelProfile(nil), vision...)
	inFile := map[string]bool{}
	imported := map[string]bool{} // services that came with a key
	for _, fp := range f.Providers {
		label := fp.Name
		if label == "" {
			label = fp.ID
		}
		base := fp.BaseURL
		service := matchKey(fp.ID, base)
		known, isKnown := config.ServiceByID(service)
		if isKnown && base == "" {
			base = known.BaseURL
		}
		skip := ""
		switch {
		case fp.APIKey == "":
			skip = "no API key"
		case service == "cloudflare" && fp.AccountID == "":
			skip = "no account ID"
		case base == "" && service != "gemini" && service != "anthropic" && service != "openai":
			skip = "no base URL"
		}
		if skip != "" {
			rep.Skipped = append(rep.Skipped, label+": "+skip)
			continue
		}
		base = strings.NewReplacer("{accountId}", fp.AccountID, "{account_id}", fp.AccountID).Replace(base)
		for _, m := range fp.Models {
			line := label + " · " + m.ID
			if inFile[service+"\x00"+m.ID] {
				rep.Skipped = append(rep.Skipped, line+": listed twice")
				continue
			}
			inFile[service+"\x00"+m.ID] = true
			sees := config.ListedVision(m.ID)
			if m.Vision != nil {
				sees = *m.Vision
			}
			matched, changed := false, false
			for _, list := range [][]config.ModelProfile{g, v} {
				for i := range list {
					p := &list[i]
					if matchKey(config.ProviderID(*p), p.BaseURL) != service || config.ModelID(p.Model, p.BaseURL) != m.ID {
						continue
					}
					matched = true
					was := *p
					p.APIKey, p.Vision = fp.APIKey, sees
					if m.Enabled != nil {
						p.Disabled = !*m.Enabled
					}
					if p.BaseURL != "" && fp.BaseURL != "" {
						p.BaseURL = base
					}
					p.Provider, p.ProviderName, p.AccountID, p.KeyURL, p.Note = service, fp.Name, fp.AccountID, fp.KeyURL, fp.Note
					if !isKnown {
						p.Provider = fp.ID
					}
					// Only what changes how the model works counts as an update.
					was.Provider, was.ProviderName, was.AccountID, was.KeyURL, was.Note = p.Provider, p.ProviderName, p.AccountID, p.KeyURL, p.Note
					changed = changed || !reflect.DeepEqual(was, *p)
				}
			}
			if !matched {
				model := m.ID
				if base == "" {
					model = service + "/" + m.ID
				}
				p := config.ModelProfile{
					Name: config.UniqueName(label+" "+m.ID, g), Model: model, APIKey: fp.APIKey, BaseURL: base,
					Vision: sees, Disabled: m.Enabled != nil && !*m.Enabled,
					Provider: fp.ID, ProviderName: fp.Name, AccountID: fp.AccountID, KeyURL: fp.KeyURL, Note: fp.Note,
				}
				if isKnown {
					p.Provider = service
				}
				if _, err := providers.NewAnyLLMAdapter(p.Model, p.APIKey, p.BaseURL); err != nil {
					rep.Skipped = append(rep.Skipped, line+": PixDroid cannot use it")
					continue
				}
				g = append(g, p)
				rep.Added = append(rep.Added, line)
			} else if changed {
				rep.Updated = append(rep.Updated, line)
			} else {
				rep.Skipped = append(rep.Skipped, line+": already saved")
			}
			imported[service] = true
		}
	}
	if len(imported) > 0 {
		for _, p := range config.AddVisionDefaults(g)[len(g):] {
			if imported[config.ProviderID(p)] {
				g = append(g, p)
				rep.Added = append(rep.Added, config.ProviderID(p)+" · "+config.ModelID(p.Model, p.BaseURL)+" (vision)")
			}
		}
	}
	return g, v, rep
}

// POST /api/models/export {"keys":true} → {"markdown":"..."}
func (s *Server) handleExportModels(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Keys bool `json:"keys"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 4<<10)).Decode(&in); err != nil {
		writeJSONError(w, http.StatusBadRequest, "invalid JSON")
		return
	}
	s.cfg.RLock()
	general := append([]config.ModelProfile(nil), s.cfg.Models.Profiles...)
	if len(general) == 0 && s.cfg.LLM.APIKey != "" {
		general = []config.ModelProfile{s.cfg.LLMProfile()}
	}
	md, err := exportModels(general, s.cfg.Vision.Profiles, in.Keys)
	s.cfg.RUnlock()
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "could not write the list")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"markdown": md})
}

// POST /api/models/import {"markdown":"...","apply":false} previews; apply=true saves.
func (s *Server) handleImportModels(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Markdown string `json:"markdown"`
		Apply    bool   `json:"apply"`
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxModelFile*2)).Decode(&in); err != nil {
		writeJSONError(w, http.StatusBadRequest, errBadFile.Error())
		return
	}
	f, err := parseModelFile(in.Markdown)
	if err != nil {
		writeJSONError(w, http.StatusBadRequest, err.Error())
		return
	}
	s.cfg.Lock()
	defer s.cfg.Unlock()
	next := copyConfig(s.cfg)
	general := next.Models.Profiles
	// The single model from the LLM settings would be hidden by a saved list, so it joins the list.
	fresh := len(general) == 0
	if fresh && next.LLM.APIKey != "" {
		general = []config.ModelProfile{next.LLMProfile()}
	}
	g, v, rep := mergeModelFile(f, general, next.Vision.Profiles)
	if !in.Apply || len(rep.Added)+len(rep.Updated) == 0 {
		writeJSON(w, http.StatusOK, rep)
		return
	}
	next.Models.Profiles, next.Vision.Profiles = g, v
	if fresh {
		next.Models.AutoSwap = true
	}
	next.Models.Active = enabledActive(g, next.Models.Active)
	mirrorActive(next)
	if s.models != nil {
		if err = s.models.Reload(next); err != nil {
			_ = s.models.Reload(s.cfg)
		}
	}
	if err == nil {
		err = config.SaveConfigLocked(s.configPath, next)
	}
	if err != nil {
		writeJSONError(w, http.StatusInternalServerError, "could not save the imported models")
		return
	}
	s.cfg.CopyFrom(next)
	writeJSON(w, http.StatusOK, rep)
}

// enabledActive keeps active when it names a model that is switched on, else picks the first that is.
func enabledActive(list []config.ModelProfile, active string) string {
	first := ""
	for _, p := range list {
		if p.Disabled {
			continue
		}
		if p.Name == active {
			return active
		}
		if first == "" {
			first = p.Name
		}
	}
	if first == "" && len(list) > 0 {
		return list[0].Name
	}
	return first
}
