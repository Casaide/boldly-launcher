package main

import (
	"net/http"
	"testing"
)

// A name that can't be looked up reads as offline, so pkg install says what to do.
func TestOffline(t *testing.T) {
	c := &http.Client{Transport: &http.Transport{}}
	_, err := c.Get("https://boldly-test.invalid/x")
	if err == nil || !offline(err) {
		t.Fatalf("not seen as offline: %v", err)
	}
}
