package httpapi

import (
	"net"
	"net/http"
	"net/netip"
	"sync"
	"time"

	"github.com/GabrieleGroppo/pallino/cloud/internal/auth"
)

type attempts struct {
	count int
	reset time.Time
}
type rateLimiter struct {
	mu        sync.Mutex
	max       int
	entries   map[string]attempts
	nextSweep time.Time
}

// newRateLimiter allows max requests per key in each one-minute window.
func newRateLimiter(max int) *rateLimiter {
	return &rateLimiter{max: max, entries: make(map[string]attempts)}
}

func (l *rateLimiter) allow(key string, now time.Time) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	if !now.Before(l.nextSweep) {
		for key, entry := range l.entries {
			if !now.Before(entry.reset) {
				delete(l.entries, key)
			}
		}
		l.nextSweep = now.Add(time.Minute)
	}
	entry, exists := l.entries[key]
	if !exists || !now.Before(entry.reset) {
		if !exists && len(l.entries) >= 10000 {
			return false
		}
		entry = attempts{reset: now.Add(time.Minute)}
	}
	if entry.count >= l.max {
		return false
	}
	entry.count++
	l.entries[key] = entry
	return true
}

// counting reports whether key has asked something in the minute it is in.
func (l *rateLimiter) counting(key string, now time.Time) bool {
	l.mu.Lock()
	defer l.mu.Unlock()
	entry, exists := l.entries[key]
	return exists && now.Before(entry.reset)
}

// clientIP is who a request is counted for: the address it comes from or, behind a proxy, the one the proxy names in
// Options.ClientIPHeader. The header counts only from a loopback or private address, where the proxy is: a request
// that comes straight from the internet could carry any. One that is missing, repeated or not a single address is
// ignored too, and the request counts for the proxy.
//
// An IPv6 address stands for its /64, which is what one connection is given: otherwise a client could change
// address at every request and never be limited.
func (a *API) clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	ip, err := netip.ParseAddr(host)
	if err != nil {
		return host
	}
	ip = ip.Unmap()
	if a.options.ClientIPHeader != "" && (ip.IsLoopback() || ip.IsPrivate()) {
		if values := r.Header.Values(a.options.ClientIPHeader); len(values) == 1 {
			if named, err := netip.ParseAddr(values[0]); err == nil {
				ip = named.Unmap()
			}
		}
	}
	if ip.Is6() {
		if network, err := ip.Prefix(64); err == nil {
			return network.String()
		}
	}
	return ip.String()
}

func (a *API) expensive(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !a.limiter.allow(a.clientIP(r), time.Now()) {
			rateLimited(w)
			return
		}
		select {
		case a.hashSlots <- struct{}{}:
			defer func() { <-a.hashSlots }()
			next.ServeHTTP(w, r)
		default:
			rateLimited(w)
		}
	})
}

func rateLimited(w http.ResponseWriter) {
	w.Header().Set("Retry-After", "60")
	writeError(w, 429, "rate_limited", "too many requests; retry later")
}

// Refresh works without a bearer token and keeps a tight per-route budget;
// bearer routes share a wider per-IP budget so that clients behind a shared
// NAT can still reload snapshots after every event.
func (a *API) limited(l *rateLimiter, perRoute bool, next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		key := a.clientIP(r)
		if perRoute {
			key += ":" + r.Pattern
		}
		if !l.allow(key, time.Now()) {
			rateLimited(w)
			return
		}
		next(w, r)
	}
}

// limitedByKey is limited for the routes of an API key: each key has a budget of its own, so that a program that keeps
// the keys of many accounts and asks from one address doesn't make them share one. What comes without a key counts for
// its address, as on the other routes.
//
// The first request of a key in a minute counts for the address too, before the key is looked for: only one that exists
// gets a budget, or a client could make up a key at every request and never be limited.
func (a *API) limitedByKey(next http.HandlerFunc) http.HandlerFunc {
	byAddress := a.limited(a.apiLimiter, false, next)
	return func(w http.ResponseWriter, r *http.Request) {
		secret := apiKey(r)
		if secret == "" {
			byAddress(w, r)
			return
		}
		digest, now := auth.TokenHash(secret), time.Now()
		key := string(digest)
		if a.keyLimiter.counting(key, now) {
			if !a.keyLimiter.allow(key, now) {
				rateLimited(w)
				return
			}
			next(w, r)
			return
		}
		if !a.apiLimiter.allow(a.clientIP(r), now) {
			rateLimited(w)
			return
		}
		// Why a key is refused, or that the database can't be reached, is for the route to say.
		if a.store.CheckKey(r.Context(), digest) == nil {
			a.keyLimiter.allow(key, now)
		}
		next(w, r)
	}
}
