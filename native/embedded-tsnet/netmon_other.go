//go:build !android

package main

func updateAndroidDefaultRouteInterface(ifName string) {
	// Desktop / non-Android OSes discover default routes directly via OS APIs.
	_ = ifName
}
