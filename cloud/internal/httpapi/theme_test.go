package httpapi

import (
	"encoding/json"
	"encoding/xml"
	"io"
	"log/slog"
	"net/http/httptest"
	"regexp"
	"strconv"
	"strings"
	"testing"

	"github.com/GabrieleGroppo/pallino/cloud/internal/cloud"
)

// What the palettes look like, to anyone.
//
//   - GET /v1/theme/spaces has every palette a space can have, in order, each with a name, a colour and a shape of its own.
//   - GET /v1/theme/spaces/{palette} is that one alone; what is not a palette is 404 not_found.
//   - The SVG is well formed, and is the path in the colour.
//   - No token is asked for, any origin may read it, and it may be kept; an error may not.
func TestSpaceStyles(t *testing.T) {
	server := New(nil, slog.New(slog.NewTextHandler(io.Discard, nil)))
	get := func(path string, status int, into any) {
		t.Helper()
		response := httptest.NewRecorder()
		server.ServeHTTP(response, httptest.NewRequest("GET", path, nil))
		if response.Code != status {
			t.Fatalf("%s: %d, want %d", path, response.Code, status)
		}
		h, cache := response.Header(), "public, max-age=86400"
		if status != 200 {
			cache = "no-store"
		} else if h.Get("Access-Control-Allow-Origin") != "*" {
			t.Errorf("%s: only its own origin may read it", path)
		}
		if h.Get("Content-Type") != "application/json" || h.Get("Cache-Control") != cache {
			t.Errorf("%s: headers %v", path, h)
		}
		if err := json.Unmarshal(response.Body.Bytes(), into); err != nil {
			t.Fatalf("%s: %v", path, err)
		}
	}
	type style struct {
		Palette                *int
		Name, Color, Path, SVG string
	}
	var all struct{ Spaces []style }
	get("/v1/theme/spaces", 200, &all)
	if n := len(all.Spaces); !cloud.ValidPalette(n-1) || cloud.ValidPalette(n) {
		t.Fatalf("%d styles, not one for each palette", n)
	}
	seen := map[string]bool{}
	for i, s := range all.Spaces {
		if s.Palette == nil || *s.Palette != i || s.Name == "" || !regexp.MustCompile(`^#[0-9A-F]{6}$`).MatchString(s.Color) || !strings.HasPrefix(s.Path, "M") {
			t.Errorf("style %d: %+v", i, s)
		}
		for _, v := range []string{s.Name, s.Color, s.Path} {
			if seen[v] {
				t.Errorf("style %d has another's %s", i, v)
			}
			seen[v] = true
		}
		var drawn struct {
			XMLName xml.Name `xml:"http://www.w3.org/2000/svg svg"`
			ViewBox string   `xml:"viewBox,attr"`
			Path    struct {
				Fill string `xml:"fill,attr"`
				D    string `xml:"d,attr"`
			} `xml:"path"`
		}
		if err := xml.Unmarshal([]byte(s.SVG), &drawn); err != nil || drawn.ViewBox != "0 0 24 24" || drawn.Path.Fill != s.Color || drawn.Path.D != s.Path {
			t.Errorf("style %d: svg %s, %v", i, s.SVG, err)
		}
		var one style
		get("/v1/theme/spaces/"+strconv.Itoa(i), 200, &one)
		if one.Palette == nil || *one.Palette != i || one.SVG != s.SVG || one.Name != s.Name {
			t.Errorf("style %d alone: %+v", i, one)
		}
	}
	for _, none := range []string{strconv.Itoa(len(all.Spaces)), "-1", "red", "1000"} {
		var e struct{ Error struct{ Code string } }
		if get("/v1/theme/spaces/"+none, 404, &e); e.Error.Code != "not_found" {
			t.Errorf("palette %s: %+v", none, e)
		}
	}
}
