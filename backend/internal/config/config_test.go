package config

import (
	"os"
	"path/filepath"
	"testing"
)

func writeDotEnv(t *testing.T, body string) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), ".env")
	if err := os.WriteFile(path, []byte(body), 0o600); err != nil {
		t.Fatal(err)
	}
	return path
}

func TestLoadDotEnvParsesFile(t *testing.T) {
	keys := []string{"T_DOTENV_PLAIN", "T_DOTENV_EXPORT", "T_DOTENV_DOUBLE", "T_DOTENV_SINGLE", "T_DOTENV_EQUALS", "T_DOTENV_SPACED", "T_DOTENV_COMMENT", "T_DOTENV_HASH"}
	for _, k := range keys {
		os.Unsetenv(k)
		t.Cleanup(func() { os.Unsetenv(k) })
	}
	path := writeDotEnv(t, "# a comment\r\n"+
		"\r\n"+
		"T_DOTENV_PLAIN=hello\r\n"+
		"export T_DOTENV_EXPORT=exported\r\n"+
		"T_DOTENV_DOUBLE=\"a b & c\"\r\n"+
		"T_DOTENV_SINGLE='single value'\r\n"+
		"T_DOTENV_EQUALS=base64==&x=1\r\n"+
		"T_DOTENV_SPACED =  spaced  \r\n"+
		"T_DOTENV_COMMENT=value   # pasted note\r\n"+
		"T_DOTENV_HASH=abc#def\r\n"+
		"not a pair\r\n"+
		"=no-key\r\n")

	loadDotEnv(path)

	want := map[string]string{
		"T_DOTENV_PLAIN":   "hello",
		"T_DOTENV_EXPORT":  "exported",
		"T_DOTENV_DOUBLE":  "a b & c",
		"T_DOTENV_SINGLE":  "single value",
		"T_DOTENV_EQUALS":  "base64==&x=1",
		"T_DOTENV_SPACED":  "spaced",
		"T_DOTENV_COMMENT": "value",
		"T_DOTENV_HASH":    "abc#def",
	}
	for k, w := range want {
		if got := os.Getenv(k); got != w {
			t.Errorf("%s = %q, want %q", k, got, w)
		}
	}
}

func TestLoadDotEnvKeepsRealEnvironment(t *testing.T) {
	t.Setenv("T_DOTENV_KEEP", "real")
	os.Unsetenv("T_DOTENV_NEW")
	t.Cleanup(func() { os.Unsetenv("T_DOTENV_NEW") })
	path := writeDotEnv(t, "T_DOTENV_KEEP=from-file\nT_DOTENV_NEW=fresh\n")

	loadDotEnv(path)

	if got := os.Getenv("T_DOTENV_KEEP"); got != "real" {
		t.Errorf("real env var was overridden: %q", got)
	}
	if got := os.Getenv("T_DOTENV_NEW"); got != "fresh" {
		t.Errorf("unset key not loaded: %q", got)
	}
}

func TestLoadDotEnvMissingFileIsIgnored(t *testing.T) {
	loadDotEnv(filepath.Join(t.TempDir(), "missing.env"))
}

func TestLoadReadsDotEnvFromWorkingDirectory(t *testing.T) {
	prev, had := os.LookupEnv("DATABASE_URL")
	if err := os.Unsetenv("DATABASE_URL"); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		if had {
			_ = os.Setenv("DATABASE_URL", prev)
		}
	})
	t.Chdir(t.TempDir())
	if err := os.WriteFile(".env", []byte("DATABASE_URL=postgres://from-dotenv/db?sslmode=require&channel_binding=require\n"), 0o600); err != nil {
		t.Fatal(err)
	}

	cfg, err := Load()

	if err != nil {
		t.Fatal(err)
	}
	if cfg.DatabaseURL != "postgres://from-dotenv/db?sslmode=require&channel_binding=require" {
		t.Errorf("DatabaseURL = %q, want the value from .env", cfg.DatabaseURL)
	}
}
