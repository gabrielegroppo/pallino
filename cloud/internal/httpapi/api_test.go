package httpapi

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/version"
)

func TestRequestValidationAndAuthentication(t *testing.T) {
	handler := New(nil, slog.New(slog.NewTextHandler(io.Discard, nil)))
	for _, tc := range []struct {
		method, path, body, contentType string
		status                          int
	}{
		{"GET", "/health/live", "", "", 200},
		{"GET", "/v1/users/me", "", "", 401},
		{"POST", "/v1/auth/login", `{}`, "text/plain", 415},
		{"POST", "/v1/auth/login", `{"unexpected":true}`, "application/json", 400},
		{"POST", "/v1/auth/login", `{} {}`, "application/json", 400},
		{"POST", "/v1/auth/register", `{"email":"broken"}`, "application/json", 400},
		{"POST", "/v1/auth/login", `{"email":"` + strings.Repeat("a", 17*1024) + `"}`, "application/json", 413},
	} {
		request := httptest.NewRequest(tc.method, tc.path, strings.NewReader(tc.body))
		request.Header.Set("Content-Type", tc.contentType)
		response := httptest.NewRecorder()
		handler.ServeHTTP(response, request)
		if response.Code != tc.status {
			t.Errorf("%s %s: status %d, want %d", tc.method, tc.path, response.Code, tc.status)
		}
		if response.Header().Get("Cache-Control") != "no-store" {
			t.Fatal("missing no-store")
		}
	}
}

// Whoever runs the server, and scripts/smoke.py, can tell which version answers.
func TestLiveSaysTheVersion(t *testing.T) {
	response := httptest.NewRecorder()
	New(nil, slog.New(slog.NewTextHandler(io.Discard, nil))).ServeHTTP(response, httptest.NewRequest("GET", "/health/live", nil))
	var body map[string]string
	if err := json.NewDecoder(response.Body).Decode(&body); err != nil {
		t.Fatal(err)
	}
	if response.Code != 200 || body["status"] != "ok" || body["version"] != version.String() {
		t.Fatalf("status %d, body %v, want ok and %s", response.Code, body, version.String())
	}
}

func TestIPLimiter(t *testing.T) {
	limiter := newIPLimiter(20)
	now := time.Now()
	for range 20 {
		if !limiter.allow("127.0.0.1", now) {
			t.Fatal("limited too early")
		}
	}
	if limiter.allow("127.0.0.1", now) {
		t.Fatal("did not limit")
	}
	if !limiter.allow("127.0.0.2", now) {
		t.Fatal("limited another IP")
	}
	if !limiter.allow("127.0.0.1", now.Add(time.Minute)) {
		t.Fatal("did not reset")
	}
	for range 10001 {
		limiter.allow(time.Now().String(), now)
	}
	if len(limiter.entries) > 10000 {
		t.Fatal("unbounded limiter")
	}
}

// Who a request is counted for: the address it comes from, or the one the proxy names.
//
//   - Without a header to read, or from an address on the internet, what the header says is not believed.
//   - From the proxy (loopback or private) it is, unless it is missing, repeated or not one address.
//   - An IPv6 address is its /64; an IPv4 one written as IPv6 is the IPv4 one.
func TestClientIP(t *testing.T) {
	const cf = "CF-Connecting-IP"
	for _, tc := range []struct {
		name, header, from string
		says               []string
		want               string
	}{
		{"no proxy", "", "203.0.113.7:5000", nil, "203.0.113.7"},
		{"no header configured", "", "127.0.0.1:5000", []string{"203.0.113.7"}, "127.0.0.1"},
		{"the tunnel, on the same host", cf, "127.0.0.1:5000", []string{"203.0.113.7"}, "203.0.113.7"},
		{"the tunnel, through Docker", cf, "172.18.0.1:5000", []string{"203.0.113.7"}, "203.0.113.7"},
		{"straight from the internet", cf, "198.51.100.9:5000", []string{"203.0.113.7"}, "198.51.100.9"},
		{"header missing", cf, "172.18.0.1:5000", nil, "172.18.0.1"},
		{"header repeated", cf, "172.18.0.1:5000", []string{"203.0.113.7", "203.0.113.8"}, "172.18.0.1"},
		{"a list", cf, "172.18.0.1:5000", []string{"203.0.113.7, 203.0.113.8"}, "172.18.0.1"},
		{"not an address", cf, "172.18.0.1:5000", []string{"anna"}, "172.18.0.1"},
		{"IPv6", cf, "[::1]:5000", []string{"2001:db8:1:2:aaaa::1"}, "2001:db8:1:2::/64"},
		{"IPv6, its neighbour", cf, "[::1]:5000", []string{"2001:db8:1:2:bbbb::9"}, "2001:db8:1:2::/64"},
		{"IPv4 as IPv6", cf, "[::ffff:172.18.0.1]:5000", []string{"::ffff:203.0.113.7"}, "203.0.113.7"},
	} {
		a := &API{options: Options{ClientIPHeader: tc.header}}
		r := httptest.NewRequest("GET", "/v1/spaces", nil)
		r.RemoteAddr = tc.from
		for _, v := range tc.says {
			r.Header.Add(cf, v)
		}
		if got := a.clientIP(r); got != tc.want {
			t.Errorf("%s: %s, want %s", tc.name, got, tc.want)
		}
	}
}

// Behind the proxy one client that asks too much is stopped, and the others are not.
func TestLimitsCountEachClientBehindTheProxy(t *testing.T) {
	a := &API{options: Options{ClientIPHeader: "CF-Connecting-IP"}, limiter: newIPLimiter(2), apiLimiter: newIPLimiter(2), hashSlots: make(chan struct{}, 1)}
	ok := func(w http.ResponseWriter, _ *http.Request) { w.WriteHeader(200) }
	for name, handler := range map[string]http.Handler{"login": a.expensive(http.HandlerFunc(ok)), "bearer": a.limited(a.apiLimiter, false, ok)} {
		ask := func(client string) int {
			r := httptest.NewRequest("GET", "/", nil)
			r.RemoteAddr = "172.18.0.1:5000"
			r.Header.Set("CF-Connecting-IP", client)
			response := httptest.NewRecorder()
			handler.ServeHTTP(response, r)
			return response.Code
		}
		for i, want := range []int{200, 200, 429} {
			if got := ask("203.0.113.7"); got != want {
				t.Errorf("%s: request %d is %d, want %d", name, i+1, got, want)
			}
		}
		if got := ask("203.0.113.8"); got != 200 {
			t.Errorf("%s: another client is %d", name, got)
		}
	}
}

func TestHashConcurrencyLimit(t *testing.T) {
	a := &API{limiter: newIPLimiter(20), hashSlots: make(chan struct{}, 1)}
	a.hashSlots <- struct{}{}
	called := false
	handler := a.expensive(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { called = true }))
	response := httptest.NewRecorder()
	request := httptest.NewRequest("POST", "/v1/auth/login", nil)
	handler.ServeHTTP(response, request)
	if called || response.Code != 429 {
		t.Fatal("hash limit not enforced")
	}
	<-a.hashSlots
	response = httptest.NewRecorder()
	handler.ServeHTTP(response, request)
	if !called || len(a.hashSlots) != 0 {
		t.Fatal("hash slot leaked")
	}
}
