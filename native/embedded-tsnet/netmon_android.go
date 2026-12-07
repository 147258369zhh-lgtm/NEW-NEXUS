//go:build android

package main

import "tailscale.com/net/netmon"

func updateAndroidDefaultRouteInterface(ifName string) {
	if ifName != "" {
		netmon.UpdateLastKnownDefaultRouteInterface(ifName)
	}
}
