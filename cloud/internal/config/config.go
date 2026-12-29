package config

import (
	"encoding/base64"
	"errors"
	"net"
	"net/url"
	"os"
	"regexp"
	"strconv"

	"github.com/GabrieleGroppo/pallino/cloud/internal/github"
	"github.com/GabrieleGroppo/pallino/cloud/internal/mail"
)

type Config struct {
	Address              string
	DatabaseURL          string
	DirectDatabaseURL    string
	RegistrationDisabled bool
	FCMCredentialsFile   string

	// PublicURL (PUBLIC_URL) is the origin invitation links start with: http or https, a host, no path,
	// query or trailing slash. Default http://localhost:8080.
	PublicURL string
	// BlobDir (BLOB_DIR) is the directory of the images, created when missing. Empty: the server keeps no images,
	// and says so in its capabilities.
	BlobDir string
	// WebDir (WEB_DIR) is pallino-web's build, served at the server's origin next to the API. Empty: no web app.
	WebDir string
	// Mail is the SMTP server the messages go through (SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD,
	// SMTP_SECURITY) and their sender (MAIL_FROM). Without a host the server sends none, and a forgotten password
	// can't be recovered.
	Mail mail.Config
	// GitHub is the GitHub App accounts connect with (GITHUB_CLIENT_ID, GITHUB_APP_SLUG) and the key its tokens are
	// sealed with (GITHUB_TOKEN_KEY). Without a client ID the server has no GitHub issues.
	GitHub github.Config
}

func Load() (Config, error) {
	c := Config{FCMCredentialsFile: os.Getenv("FCM_CREDENTIALS_FILE"), Address: os.Getenv("HTTP_ADDR"), DatabaseURL: os.Getenv("DATABASE_URL"), DirectDatabaseURL: os.Getenv("DIRECT_DATABASE_URL"),
		BlobDir: os.Getenv("BLOB_DIR"), WebDir: os.Getenv("WEB_DIR")}
	if c.Address == "" {
		c.Address = ":8080"
	}
	if c.DatabaseURL == "" {
		return c, errors.New("DATABASE_URL is required")
	}
	if _, _, err := net.SplitHostPort(c.Address); err != nil {
		return c, errors.New("HTTP_ADDR must be host:port")
	}
	if c.DirectDatabaseURL == "" {
		c.DirectDatabaseURL = c.DatabaseURL
	}
	c.PublicURL = os.Getenv("PUBLIC_URL")
	if c.PublicURL == "" {
		c.PublicURL = "http://localhost:8080"
	}
	if u, err := url.Parse(c.PublicURL); err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" || u.Hostname() == "" ||
		u.User != nil || u.Path != "" || u.RawQuery != "" || u.Fragment != "" || u.Opaque != "" || u.ForceQuery || u.String() != c.PublicURL {
		return c, errors.New("PUBLIC_URL must be an http or https origin, with no path")
	}
	switch os.Getenv("REGISTRATION_MODE") {
	case "", "open":
	case "disabled":
		c.RegistrationDisabled = true
	default:
		return c, errors.New("REGISTRATION_MODE must be open or disabled")
	}
	var err error
	if c.Mail, err = loadMail(); err != nil {
		return c, err
	}
	c.GitHub, err = loadGitHub()
	return c, err
}

var slugPattern = regexp.MustCompile(`^[a-z0-9][a-z0-9-]*$`)

// loadGitHub: the three go together, since a server that lost the key could not open what it kept with it.
func loadGitHub() (github.Config, error) {
	g := github.Config{ClientID: os.Getenv("GITHUB_CLIENT_ID"), Slug: os.Getenv("GITHUB_APP_SLUG")}
	key := os.Getenv("GITHUB_TOKEN_KEY")
	if g.ClientID == "" {
		if g.Slug != "" || key != "" {
			return github.Config{}, errors.New("GITHUB_CLIENT_ID is required with GITHUB_APP_SLUG and GITHUB_TOKEN_KEY")
		}
		return github.Config{}, nil
	}
	if !slugPattern.MatchString(g.Slug) {
		return g, errors.New("GITHUB_APP_SLUG must be the name in the address of the GitHub App, github.com/apps/…")
	}
	var err error
	if g.Key, err = base64.StdEncoding.DecodeString(key); err != nil || len(g.Key) != github.KeySize {
		return g, errors.New("GITHUB_TOKEN_KEY must be 32 bytes in base64 (openssl rand -base64 32)")
	}
	return g, nil
}

// loadMail: port 587 and STARTTLS unless said otherwise; 465 and 2465 are the ports of TLS from the first byte.
func loadMail() (mail.Config, error) {
	m := mail.Config{Host: os.Getenv("SMTP_HOST"), Port: os.Getenv("SMTP_PORT"), Username: os.Getenv("SMTP_USERNAME"), Password: os.Getenv("SMTP_PASSWORD"),
		Security: mail.Security(os.Getenv("SMTP_SECURITY")), From: os.Getenv("MAIL_FROM")}
	if m.Host == "" {
		return mail.Config{}, nil
	}
	if m.From == "" {
		return m, errors.New("MAIL_FROM is required with SMTP_HOST")
	}
	if m.Port == "" {
		m.Port = "587"
	}
	if n, err := strconv.ParseUint(m.Port, 10, 16); err != nil || n == 0 {
		return m, errors.New("SMTP_PORT must be a port number")
	}
	if (m.Username == "") != (m.Password == "") {
		return m, errors.New("SMTP_USERNAME and SMTP_PASSWORD go together")
	}
	switch m.Security {
	case "":
		m.Security = mail.StartTLS
		if m.Port == "465" || m.Port == "2465" {
			m.Security = mail.TLS
		}
	case mail.StartTLS, mail.TLS, mail.Off:
	default:
		return m, errors.New("SMTP_SECURITY must be starttls, tls or off")
	}
	return m, nil
}
