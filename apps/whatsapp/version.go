package main

import (
	"context"
	"fmt"
	"os"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/store"
)

// versionLookupTimeout bounds how long startup waits for web.whatsapp.com.
const versionLookupTimeout = 10 * time.Second

// refreshClientVersion makes the bridge announce the WhatsApp Web version that
// is live today instead of the one compiled into whatsmeow.
//
// whatsmeow ships a fixed version that falls behind between releases, and
// WhatsApp refuses to link a device whose version it considers outdated (the
// pairing fails with "client outdated"). The live version is read once, before
// any client connects: store.SetWAVersion writes package globals that every
// connection reads, so changing it later would race with connects in flight.
// Only a newer version replaces the built-in one, and on any failure the
// built-in version stays.
func refreshClientVersion(ctx context.Context) {
	ctx, cancel := context.WithTimeout(ctx, versionLookupTimeout)
	defer cancel()

	current := store.GetWAVersion()
	latest, err := whatsmeow.GetLatestVersion(ctx, nil)
	if err != nil {
		fmt.Fprintf(os.Stderr, "[WhatsApp] Could not read the live WhatsApp Web version, using %s: %v\n", current, err)
		return
	}
	if !current.LessThan(*latest) {
		fmt.Printf("[WhatsApp] Using WhatsApp Web version %s\n", current)
		return
	}
	store.SetWAVersion(*latest)
	fmt.Printf("[WhatsApp] Using WhatsApp Web version %s (built in: %s)\n", *latest, current)
}
