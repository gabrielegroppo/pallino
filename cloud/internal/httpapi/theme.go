package httpapi

import (
	"bytes"
	_ "embed"
	"encoding/json"
	"fmt"
	"net/http"
	"strconv"
)

// themeSpaces is how the apps draw the spaces of each palette, in order. It comes from Pallino Web's palettes.ts and
// spaceShapes.ts, and a test there (themeApi.test.ts) says when they no longer match.
//
//go:embed theme_spaces.json
var themeSpaces []byte

// spaceStyleDTO is how a space with that palette looks: what a program needs to show it as Pallino does.
type spaceStyleDTO struct {
	Palette int    `json:"palette"`
	Name    string `json:"name"`
	Color   string `json:"color"`
	Path    string `json:"path"`
	SVG     string `json:"svg"`
}

type spaceStylesDTO struct {
	Spaces []spaceStyleDTO `json:"spaces"`
}

func spaceStyles() []spaceStyleDTO {
	var styles []spaceStyleDTO
	if err := json.Unmarshal(themeSpaces, &styles); err != nil {
		panic(err) // the file is in the binary: every test that makes a server would find it
	}
	for i := range styles {
		s := &styles[i]
		s.Palette = i
		s.SVG = fmt.Sprintf(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path fill="%s" fill-rule="evenodd" d="%s"/></svg>`, s.Color, s.Path)
	}
	return styles
}

// themeRoutes: what the numbers of the API look like (docs/API.md, "Stile degli space"). They ask for no token and
// say nothing of anyone, so any page may read them, from any origin, and keep them for a day.
func (a *API) themeRoutes(mux *http.ServeMux) {
	styles := spaceStyles()
	all := themeBody(spaceStylesDTO{styles})
	each := make([][]byte, len(styles))
	for i, s := range styles {
		each[i] = themeBody(s)
	}
	answer := func(w http.ResponseWriter, body []byte) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "public, max-age=86400")
		_, _ = w.Write(body)
	}
	mux.HandleFunc("GET /v1/theme/spaces", func(w http.ResponseWriter, r *http.Request) { answer(w, all) })
	mux.HandleFunc("GET /v1/theme/spaces/{palette}", func(w http.ResponseWriter, r *http.Request) {
		palette, err := strconv.ParseUint(r.PathValue("palette"), 10, 8)
		if err != nil || palette >= uint64(len(each)) {
			writeError(w, 404, "not_found", "no such palette")
			return
		}
		answer(w, each[palette])
	})
}

// themeBody is v as JSON, with the marks of its SVG as they are: writeJSON would escape them, and hide it from a reader.
func themeBody(v any) []byte {
	var b bytes.Buffer
	encoder := json.NewEncoder(&b)
	encoder.SetEscapeHTML(false)
	if err := encoder.Encode(v); err != nil {
		panic(err)
	}
	return b.Bytes()
}
