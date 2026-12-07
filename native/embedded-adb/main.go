package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"time"
)

const (
	nexoAdbVersion    = "1.0.41-nexo"
	bridgeLocalSerial = "nexo-local-wireless"
)

type savedTargets struct {
	Targets []string `json:"targets"`
}

func targetsPath() string {
	dir := adbHomeDir()
	_ = os.MkdirAll(dir, 0o700)
	return filepath.Join(dir, "nexo_adb_targets.json")
}

func loadTargets() []string {
	raw, err := os.ReadFile(targetsPath())
	if err != nil {
		return nil
	}
	var st savedTargets
	if err := json.Unmarshal(raw, &st); err != nil {
		return nil
	}
	return st.Targets
}

func saveTargets(list []string) {
	seen := map[string]bool{}
	clean := make([]string, 0, len(list))
	for _, t := range list {
		t = strings.TrimSpace(t)
		if t != "" && !seen[t] {
			seen[t] = true
			clean = append(clean, t)
		}
	}
	sort.Strings(clean)
	raw, err := json.MarshalIndent(savedTargets{Targets: clean}, "", "  ")
	if err == nil {
		_ = os.WriteFile(targetsPath(), raw, 0o600)
	}
}

type bridgeDevicesResp struct {
	Paired    bool   `json:"paired"`
	Enabled   bool   `json:"enabled"`
	Connected bool   `json:"connected"`
	Serial    string `json:"serial"`
	Model     string `json:"model"`
	Reason    string `json:"reason"`
}

type bridgeShellReq struct {
	Command string `json:"command"`
	ExecOut bool   `json:"execOut"`
}

type bridgeShellResp struct {
	Ok        bool   `json:"ok"`
	ExitCode  int    `json:"exitCode"`
	Stdout    string `json:"stdout"`
	Stderr    string `json:"stderr"`
	ErrorCode string `json:"errorCode"`
}

func bridgeConfig() (string, string, bool) {
	port := strings.TrimSpace(os.Getenv("NEXO_ADB_BRIDGE_PORT"))
	token := strings.TrimSpace(os.Getenv("NEXO_ADB_BRIDGE_TOKEN"))
	if port == "" || token == "" {
		return "", "", false
	}
	return "http://127.0.0.1:" + port, token, true
}

func queryBridgeDevice() (*bridgeDevicesResp, error) {
	base, token, ok := bridgeConfig()
	if !ok {
		return nil, errors.New("bridge not configured")
	}
	req, err := http.NewRequest("GET", base+"/v1/devices", nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+token)
	cli := &http.Client{Timeout: 4 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return nil, fmt.Errorf("bridge status %d", resp.StatusCode)
	}
	var out bridgeDevicesResp
	if err := json.NewDecoder(resp.Body).Decode(&out); err != nil {
		return nil, err
	}
	return &out, nil
}

func runBridgeShell(command string, execOut bool) int {
	base, token, ok := bridgeConfig()
	if !ok {
		fmt.Fprintln(os.Stderr, "error: Nexo Wireless ADB bridge not active; run 'adb connect <host:port>' or pair Wireless Debugging in Nexo settings")
		return 1
	}
	body, _ := json.Marshal(bridgeShellReq{Command: command, ExecOut: execOut})
	req, err := http.NewRequest("POST", base+"/v1/shell", bytes.NewReader(body))
	if err != nil {
		fmt.Fprintln(os.Stderr, "error:", err)
		return 1
	}
	req.Header.Set("Authorization", "Bearer "+token)
	req.Header.Set("Content-Type", "application/json")
	cli := &http.Client{Timeout: 120 * time.Second}
	resp, err := cli.Do(req)
	if err != nil {
		fmt.Fprintln(os.Stderr, "error: bridge request failed:", err)
		return 1
	}
	defer resp.Body.Close()
	var out bridgeShellResp
	if err := json.NewDecoder(resp.Body).Decode(&out); err != nil {
		fmt.Fprintln(os.Stderr, "error: invalid bridge response:", err)
		return 1
	}
	if out.Stdout != "" {
		_, _ = io.WriteString(os.Stdout, out.Stdout)
	}
	if out.Stderr != "" {
		_, _ = io.WriteString(os.Stderr, out.Stderr)
	}
	if !out.Ok {
		if out.Stderr == "" {
			fmt.Fprintf(os.Stderr, "error: wireless adb command failed (%s)\n", out.ErrorCode)
		}
		if out.ExitCode != 0 {
			return out.ExitCode
		}
		return 1
	}
	return out.ExitCode
}

func resolveTarget(explicitSerial string) (string, bool, error) {
	if explicitSerial != "" {
		if explicitSerial == bridgeLocalSerial {
			return bridgeLocalSerial, true, nil
		}
		return explicitSerial, false, nil
	}
	if envSerial := strings.TrimSpace(os.Getenv("ANDROID_SERIAL")); envSerial != "" {
		return envSerial, envSerial == bridgeLocalSerial, nil
	}
	targets := loadTargets()
	if len(targets) == 1 {
		return targets[0], false, nil
	}
	if dev, err := queryBridgeDevice(); err == nil && dev.Paired && dev.Enabled {
		return bridgeLocalSerial, true, nil
	}
	if len(targets) > 0 {
		return targets[0], false, nil
	}
	return "", false, errors.New("no devices/emulators found (pair Wireless Debugging in Nexo settings or run 'adb connect <host:port>')")
}

func printHelp() {
	fmt.Println("Android Debug Bridge (Nexo Integrated Static ARM64)")
	fmt.Println("Version:", nexoAdbVersion)
	fmt.Println("Usage: adb [-s <serial>] <command> [args...]")
	fmt.Println("Commands:")
	fmt.Println("  version                show version")
	fmt.Println("  devices [-l]           list connected devices (Nexo Wireless ADB + TCP targets)")
	fmt.Println("  connect <host[:port]>  connect to a TCP ADB device")
	fmt.Println("  disconnect [target]    disconnect TCP ADB target(s)")
	fmt.Println("  shell <cmd...>         run remote shell command")
	fmt.Println("  exec-out <cmd...>      run command with raw stdout")
	fmt.Println("  push <local> <remote>  copy local file to TCP device")
	fmt.Println("  pull <remote> [local]  copy file from TCP device")
	fmt.Println("  install [-r] <apk>     push and install APK")
	fmt.Println("  uninstall <package>    uninstall package")
	fmt.Println("  logcat [args...]       stream or dump device logcat")
	fmt.Println("  get-state              print device state")
	fmt.Println("  get-serialno           print active serial")
}

func run(args []string) int {
	serial := ""
	i := 0
	for i < len(args) {
		switch args[i] {
		case "-s":
			if i+1 >= len(args) {
				fmt.Fprintln(os.Stderr, "error: -s requires a serial")
				return 1
			}
			serial = args[i+1]
			i += 2
		case "-d", "-e":
			i++
		case "--version", "version":
			fmt.Printf("Android Debug Bridge version %s\nInstalled as Nexo built-in ADB\n", nexoAdbVersion)
			return 0
		case "--help", "-h", "help":
			printHelp()
			return 0
		default:
			goto dispatch
		}
	}
dispatch:
	if i >= len(args) {
		printHelp()
		return 0
	}
	cmd := args[i]
	rest := args[i+1:]

	switch cmd {
	case "start-server", "kill-server":
		// Stateless direct/bridge client requires no background daemon.
		return 0

	case "devices":
		longFmt := len(rest) > 0 && rest[0] == "-l"
		fmt.Println("List of devices attached")
		if dev, err := queryBridgeDevice(); err == nil && dev.Paired && dev.Enabled {
			state := "device"
			if longFmt {
				fmt.Printf("%s\t%s transport:nexo_wireless_adb model:%s\n", bridgeLocalSerial, state, strings.ReplaceAll(dev.Model, " ", "_"))
			} else {
				fmt.Printf("%s\t%s\n", bridgeLocalSerial, state)
			}
		}
		for _, t := range loadTargets() {
			conn, err := dialAdbTCP(t, 2*time.Second)
			state := "offline"
			banner := ""
			if err == nil {
				state = "device"
				banner = conn.banner
				_ = conn.Close()
			}
			if longFmt && banner != "" {
				fmt.Printf("%s\t%s %s\n", t, state, banner)
			} else {
				fmt.Printf("%s\t%s\n", t, state)
			}
		}
		return 0

	case "connect":
		if len(rest) < 1 {
			fmt.Fprintln(os.Stderr, "usage: adb connect <host[:port]>")
			return 1
		}
		target := rest[0]
		if !strings.Contains(target, ":") {
			target += ":5555"
		}
		conn, err := dialAdbTCP(target, 8*time.Second)
		if err != nil {
			fmt.Fprintf(os.Stderr, "failed to connect to %s: %v\n", target, err)
			return 1
		}
		_ = conn.Close()
		saveTargets(append(loadTargets(), target))
		fmt.Printf("connected to %s\n", target)
		return 0

	case "disconnect":
		if len(rest) == 0 {
			saveTargets(nil)
			fmt.Println("disconnected everything")
			return 0
		}
		drop := rest[0]
		if !strings.Contains(drop, ":") {
			drop += ":5555"
		}
		var kept []string
		for _, t := range loadTargets() {
			if t != drop && t != rest[0] {
				kept = append(kept, t)
			}
		}
		saveTargets(kept)
		fmt.Printf("disconnected %s\n", drop)
		return 0

	case "get-state":
		_, _, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		fmt.Println("device")
		return 0

	case "get-serialno":
		target, _, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		fmt.Println(target)
		return 0

	case "wait-for-device":
		for attempt := 0; attempt < 30; attempt++ {
			if _, _, err := resolveTarget(serial); err == nil {
				return 0
			}
			time.Sleep(1 * time.Second)
		}
		fmt.Fprintln(os.Stderr, "error: timed out waiting for device")
		return 1

	case "shell", "exec-out":
		target, useBridge, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		shellCmd := strings.Join(rest, " ")
		if shellCmd == "" {
			shellCmd = "id && uname -a"
		}
		if useBridge {
			return runBridgeShell(shellCmd, cmd == "exec-out")
		}
		conn, err := dialAdbTCP(target, 10*time.Second)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		defer conn.Close()
		svc := "shell:" + shellCmd
		if cmd == "exec-out" {
			svc = "exec:" + shellCmd
		}
		if err := conn.streamServiceTo(svc, os.Stdout); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		return 0

	case "logcat":
		return run(append([]string{"shell", "logcat"}, rest...))

	case "uninstall":
		if len(rest) < 1 {
			fmt.Fprintln(os.Stderr, "usage: adb uninstall <package>")
			return 1
		}
		return run(append([]string{"shell", "pm", "uninstall"}, rest...))

	case "push":
		if len(rest) < 2 {
			fmt.Fprintln(os.Stderr, "usage: adb push <local> <remote>")
			return 1
		}
		target, useBridge, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		if useBridge {
			fmt.Fprintln(os.Stderr, "error: adb push requires a TCP target (use 'adb connect 127.0.0.1:<port>') or copy directly to /sdcard on local device")
			return 1
		}
		conn, err := dialAdbTCP(target, 10*time.Second)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		defer conn.Close()
		if err := conn.pushFile(rest[0], rest[1]); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		fmt.Printf("%s: 1 file pushed.\n", rest[0])
		return 0

	case "pull":
		if len(rest) < 1 {
			fmt.Fprintln(os.Stderr, "usage: adb pull <remote> [local]")
			return 1
		}
		target, useBridge, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		if useBridge {
			fmt.Fprintln(os.Stderr, "error: adb pull requires a TCP target (use 'adb connect <host:port>')")
			return 1
		}
		conn, err := dialAdbTCP(target, 10*time.Second)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		defer conn.Close()
		local := ""
		if len(rest) >= 2 {
			local = rest[1]
		}
		if err := conn.pullFile(rest[0], local); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		fmt.Printf("%s: 1 file pulled.\n", rest[0])
		return 0

	case "install":
		if len(rest) < 1 {
			fmt.Fprintln(os.Stderr, "usage: adb install [-r] [-t] [-g] <apk>")
			return 1
		}
		apkPath := rest[len(rest)-1]
		flags := strings.Join(rest[:len(rest)-1], " ")
		remoteTmp := fmt.Sprintf("/data/local/tmp/nexo_install_%d.apk", time.Now().UnixNano())
		target, useBridge, err := resolveTarget(serial)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		if useBridge {
			// On local device, read apk via shell stdin into pm install!
			return runBridgeShell(fmt.Sprintf("pm install %s %q", flags, apkPath), false)
		}
		conn, err := dialAdbTCP(target, 10*time.Second)
		if err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		defer conn.Close()
		if err := conn.pushFile(apkPath, remoteTmp); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		installCmd := fmt.Sprintf("pm install %s %s; rc=$?; rm -f %s; exit $rc", flags, remoteTmp, remoteTmp)
		if err := conn.streamServiceTo("shell:"+installCmd, os.Stdout); err != nil {
			fmt.Fprintln(os.Stderr, "error:", err)
			return 1
		}
		return 0

	default:
		fmt.Fprintf(os.Stderr, "adb: unknown command %q (run 'adb help')\n", cmd)
		return 1
	}
}

func main() {
	os.Exit(run(os.Args[1:]))
}
