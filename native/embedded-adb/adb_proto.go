package main

import (
	"bytes"
	"crypto"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha1"
	"crypto/x509"
	"encoding/base64"
	"encoding/binary"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net"
	"os"
	"path/filepath"
	"strings"
	"time"
)

const (
	cmdSYNC uint32 = 0x434e5953
	cmdCNXN uint32 = 0x4e584e43
	cmdAUTH uint32 = 0x48545541
	cmdOPEN uint32 = 0x4e45504f
	cmdOKAY uint32 = 0x59414b4f
	cmdCLSE uint32 = 0x45534c43
	cmdWRTE uint32 = 0x45545257

	authToken     uint32 = 1
	authSignature uint32 = 2
	authRSAPubKey uint32 = 3

	adbVersion uint32 = 0x01000001
	adbMaxData uint32 = 256 * 1024
)

type adbPacket struct {
	command uint32
	arg0    uint32
	arg1    uint32
	data    []byte
}

type adbConn struct {
	conn     net.Conn
	maxData  uint32
	banner   string
	nextID   uint32
	localKey *rsa.PrivateKey
}

func adbHomeDir() string {
	if h := os.Getenv("HOME"); h != "" {
		return filepath.Join(h, ".android")
	}
	return filepath.Join(os.TempDir(), ".android")
}

func loadOrCreateKey() (*rsa.PrivateKey, []byte, error) {
	dir := adbHomeDir()
	_ = os.MkdirAll(dir, 0o700)
	privPath := filepath.Join(dir, "adbkey")
	var key *rsa.PrivateKey
	if raw, err := os.ReadFile(privPath); err == nil {
		if block, _ := pem.Decode(raw); block != nil {
			if k, err := x509.ParsePKCS1PrivateKey(block.Bytes); err == nil {
				key = k
			} else if pkcs8, err := x509.ParsePKCS8PrivateKey(block.Bytes); err == nil {
				if rk, ok := pkcs8.(*rsa.PrivateKey); ok {
					key = rk
				}
			}
		}
	}
	if key == nil {
		k, err := rsa.GenerateKey(rand.Reader, 2048)
		if err != nil {
			return nil, nil, err
		}
		key = k
		pemBytes := pem.EncodeToMemory(&pem.Block{
			Type:  "RSA PRIVATE KEY",
			Bytes: x509.MarshalPKCS1PrivateKey(key),
		})
		_ = os.WriteFile(privPath, pemBytes, 0o600)
	}
	pubLine, err := encodeAdbPublicKey(&key.PublicKey)
	if err != nil {
		return nil, nil, err
	}
	_ = os.WriteFile(privPath+".pub", pubLine, 0o644)
	return key, pubLine, nil
}

// encodeAdbPublicKey produces Android's RSAPublicKey binary wire struct (524 bytes) base64-encoded.
func encodeAdbPublicKey(pub *rsa.PublicKey) ([]byte, error) {
	const keyWords = 64 // 2048 / 32
	n := new(big.Int).Set(pub.N)
	r32 := new(big.Int).Lsh(big.NewInt(1), 32)
	n0inv := new(big.Int).ModInverse(new(big.Int).Mod(n, r32), r32)
	if n0inv == nil {
		return nil, errors.New("invalid RSA modulus")
	}
	n0invVal := uint32(new(big.Int).Sub(r32, n0inv).Uint64())

	rr := new(big.Int).Lsh(big.NewInt(1), 2048)
	rr.Mul(rr, rr)
	rr.Mod(rr, n)

	buf := bytes.NewBuffer(make([]byte, 0, 524))
	_ = binary.Write(buf, binary.LittleEndian, uint32(keyWords))
	_ = binary.Write(buf, binary.LittleEndian, n0invVal)

	writeLittleWords := func(v *big.Int) {
		tmp := new(big.Int).Set(v)
		mask := new(big.Int).Sub(r32, big.NewInt(1))
		for i := 0; i < keyWords; i++ {
			w := uint32(new(big.Int).And(tmp, mask).Uint64())
			_ = binary.Write(buf, binary.LittleEndian, w)
			tmp.Rsh(tmp, 32)
		}
	}
	writeLittleWords(n)
	writeLittleWords(rr)
	_ = binary.Write(buf, binary.LittleEndian, uint32(pub.E))

	encoded := base64.StdEncoding.EncodeToString(buf.Bytes()) + " nexo@android\x00"
	return []byte(encoded), nil
}

func checksum(data []byte) uint32 {
	var s uint32
	for _, b := range data {
		s += uint32(b)
	}
	return s
}

func writePacket(w io.Writer, p adbPacket) error {
	var hdr [24]byte
	binary.LittleEndian.PutUint32(hdr[0:4], p.command)
	binary.LittleEndian.PutUint32(hdr[4:8], p.arg0)
	binary.LittleEndian.PutUint32(hdr[8:12], p.arg1)
	binary.LittleEndian.PutUint32(hdr[12:16], uint32(len(p.data)))
	binary.LittleEndian.PutUint32(hdr[16:20], checksum(p.data))
	binary.LittleEndian.PutUint32(hdr[20:24], p.command^0xffffffff)
	if _, err := w.Write(hdr[:]); err != nil {
		return err
	}
	if len(p.data) > 0 {
		_, err := w.Write(p.data)
		return err
	}
	return nil
}

func readPacket(r io.Reader) (adbPacket, error) {
	var hdr [24]byte
	if _, err := io.ReadFull(r, hdr[:]); err != nil {
		return adbPacket{}, err
	}
	cmd := binary.LittleEndian.Uint32(hdr[0:4])
	arg0 := binary.LittleEndian.Uint32(hdr[4:8])
	arg1 := binary.LittleEndian.Uint32(hdr[8:12])
	length := binary.LittleEndian.Uint32(hdr[12:16])
	magic := binary.LittleEndian.Uint32(hdr[20:24])
	if cmd^0xffffffff != magic {
		return adbPacket{}, fmt.Errorf("adb bad magic: cmd=0x%x magic=0x%x", cmd, magic)
	}
	if length > 4*1024*1024 {
		return adbPacket{}, fmt.Errorf("adb packet too large: %d", length)
	}
	var data []byte
	if length > 0 {
		data = make([]byte, length)
		if _, err := io.ReadFull(r, data); err != nil {
			return adbPacket{}, err
		}
	}
	return adbPacket{command: cmd, arg0: arg0, arg1: arg1, data: data}, nil
}

func dialAdbTCP(addr string, timeout time.Duration) (*adbConn, error) {
	if !strings.Contains(addr, ":") {
		addr = addr + ":5555"
	}
	conn, err := net.DialTimeout("tcp", addr, timeout)
	if err != nil {
		return nil, err
	}
	key, pubLine, err := loadOrCreateKey()
	if err != nil {
		_ = conn.Close()
		return nil, err
	}
	_ = conn.SetDeadline(time.Now().Add(timeout))
	if err := writePacket(conn, adbPacket{
		command: cmdCNXN,
		arg0:    adbVersion,
		arg1:    adbMaxData,
		data:    []byte("host::features=shell_v2,cmd,stat_v2\x00"),
	}); err != nil {
		_ = conn.Close()
		return nil, err
	}
	sentSig := false
	for {
		pkt, err := readPacket(conn)
		if err != nil {
			_ = conn.Close()
			return nil, err
		}
		switch pkt.command {
		case cmdCNXN:
			_ = conn.SetDeadline(time.Time{})
			maxD := pkt.arg1
			if maxD == 0 || maxD > adbMaxData {
				maxD = adbMaxData
			}
			return &adbConn{
				conn:     conn,
				maxData:  maxD,
				banner:   strings.TrimRight(string(pkt.data), "\x00"),
				nextID:   1,
				localKey: key,
			}, nil
		case cmdAUTH:
			if pkt.arg0 != authToken {
				_ = conn.Close()
				return nil, fmt.Errorf("unexpected AUTH subtype %d", pkt.arg0)
			}
			if !sentSig {
				sentSig = true
				sig, err := rsa.SignPKCS1v15(rand.Reader, key, crypto.SHA1, pkt.data)
				if err != nil {
					h := sha1.Sum(pkt.data)
					sig, err = rsa.SignPKCS1v15(rand.Reader, key, crypto.SHA1, h[:])
				}
				if err != nil {
					_ = conn.Close()
					return nil, err
				}
				if err := writePacket(conn, adbPacket{command: cmdAUTH, arg0: authSignature, data: sig}); err != nil {
					_ = conn.Close()
					return nil, err
				}
			} else {
				// Allow longer wait while user confirms RSA fingerprint dialog on device.
				_ = conn.SetDeadline(time.Now().Add(45 * time.Second))
				if err := writePacket(conn, adbPacket{command: cmdAUTH, arg0: authRSAPubKey, data: pubLine}); err != nil {
					_ = conn.Close()
					return nil, err
				}
			}
		default:
			_ = conn.Close()
			return nil, fmt.Errorf("unexpected handshake command 0x%x", pkt.command)
		}
	}
}

func (c *adbConn) Close() error { return c.conn.Close() }

func (c *adbConn) openService(service string) (uint32, uint32, error) {
	localID := c.nextID
	c.nextID++
	if err := writePacket(c.conn, adbPacket{
		command: cmdOPEN,
		arg0:    localID,
		data:    append([]byte(service), 0),
	}); err != nil {
		return 0, 0, err
	}
	for {
		pkt, err := readPacket(c.conn)
		if err != nil {
			return 0, 0, err
		}
		if pkt.command == cmdOKAY && pkt.arg1 == localID {
			return localID, pkt.arg0, nil
		}
		if pkt.command == cmdCLSE && pkt.arg1 == localID {
			return 0, 0, fmt.Errorf("remote refused service %q", service)
		}
	}
}

func (c *adbConn) streamServiceTo(service string, dst io.Writer) error {
	localID, remoteID, err := c.openService(service)
	if err != nil {
		return err
	}
	for {
		pkt, err := readPacket(c.conn)
		if err != nil {
			if errors.Is(err, io.EOF) {
				return nil
			}
			return err
		}
		if pkt.arg1 != localID {
			continue
		}
		switch pkt.command {
		case cmdWRTE:
			if len(pkt.data) > 0 {
				if _, err := dst.Write(pkt.data); err != nil {
					return err
				}
			}
			if err := writePacket(c.conn, adbPacket{command: cmdOKAY, arg0: localID, arg1: remoteID}); err != nil {
				return err
			}
		case cmdCLSE:
			_ = writePacket(c.conn, adbPacket{command: cmdCLSE, arg0: localID, arg1: remoteID})
			return nil
		}
	}
}

func (c *adbConn) pushFile(localPath, remotePath string) error {
	info, err := os.Stat(localPath)
	if err != nil {
		return err
	}
	f, err := os.Open(localPath)
	if err != nil {
		return err
	}
	defer f.Close()

	localID, remoteID, err := c.openService("sync:")
	if err != nil {
		return err
	}
	sendChunk := func(payload []byte) error {
		if err := writePacket(c.conn, adbPacket{command: cmdWRTE, arg0: localID, arg1: remoteID, data: payload}); err != nil {
			return err
		}
		for {
			pkt, err := readPacket(c.conn)
			if err != nil {
				return err
			}
			if pkt.command == cmdOKAY && pkt.arg1 == localID {
				return nil
			}
			if pkt.command == cmdCLSE && pkt.arg1 == localID {
				return errors.New("sync stream closed unexpectedly")
			}
		}
	}

	spec := fmt.Sprintf("%s,%d", remotePath, 0o100644)
	var hdr [8]byte
	copy(hdr[0:4], "SEND")
	binary.LittleEndian.PutUint32(hdr[4:8], uint32(len(spec)))
	if err := sendChunk(append(hdr[:], []byte(spec)...)); err != nil {
		return err
	}
	buf := make([]byte, 32*1024)
	for {
		n, rerr := f.Read(buf)
		if n > 0 {
			var dh [8]byte
			copy(dh[0:4], "DATA")
			binary.LittleEndian.PutUint32(dh[4:8], uint32(n))
			if err := sendChunk(append(dh[:], buf[:n]...)); err != nil {
				return err
			}
		}
		if errors.Is(rerr, io.EOF) {
			break
		}
		if rerr != nil {
			return rerr
		}
	}
	var doneHdr [8]byte
	copy(doneHdr[0:4], "DONE")
	binary.LittleEndian.PutUint32(doneHdr[4:8], uint32(info.ModTime().Unix()))
	if err := sendChunk(doneHdr[:]); err != nil {
		return err
	}
	for {
		pkt, err := readPacket(c.conn)
		if err != nil {
			return err
		}
		if pkt.command == cmdWRTE && pkt.arg1 == localID {
			_ = writePacket(c.conn, adbPacket{command: cmdOKAY, arg0: localID, arg1: remoteID})
			if len(pkt.data) >= 4 && string(pkt.data[:4]) == "FAIL" {
				return fmt.Errorf("adb push failed: %s", string(pkt.data[8:]))
			}
			_ = writePacket(c.conn, adbPacket{command: cmdCLSE, arg0: localID, arg1: remoteID})
			return nil
		}
		if pkt.command == cmdCLSE && pkt.arg1 == localID {
			return nil
		}
	}
}

func (c *adbConn) pullFile(remotePath, localPath string) error {
	if localPath == "" {
		localPath = filepath.Base(remotePath)
	}
	localID, remoteID, err := c.openService("sync:")
	if err != nil {
		return err
	}
	var hdr [8]byte
	copy(hdr[0:4], "RECV")
	binary.LittleEndian.PutUint32(hdr[4:8], uint32(len(remotePath)))
	if err := writePacket(c.conn, adbPacket{
		command: cmdWRTE,
		arg0:    localID,
		arg1:    remoteID,
		data:    append(hdr[:], []byte(remotePath)...),
	}); err != nil {
		return err
	}

	out, err := os.Create(localPath)
	if err != nil {
		return err
	}
	defer out.Close()

	var pending bytes.Buffer
	for {
		pkt, err := readPacket(c.conn)
		if err != nil {
			return err
		}
		if pkt.arg1 != localID {
			continue
		}
		if pkt.command == cmdOKAY {
			continue
		}
		if pkt.command == cmdCLSE {
			return nil
		}
		if pkt.command == cmdWRTE {
			_ = writePacket(c.conn, adbPacket{command: cmdOKAY, arg0: localID, arg1: remoteID})
			pending.Write(pkt.data)
			for pending.Len() >= 8 {
				tag := string(pending.Bytes()[:4])
				sz := int(binary.LittleEndian.Uint32(pending.Bytes()[4:8]))
				switch tag {
				case "DATA":
					if pending.Len() < 8+sz {
						goto nextPacket
					}
					pending.Next(8)
					if _, err := out.Write(pending.Next(sz)); err != nil {
						return err
					}
				case "DONE":
					_ = writePacket(c.conn, adbPacket{command: cmdCLSE, arg0: localID, arg1: remoteID})
					return nil
				case "FAIL":
					if pending.Len() < 8+sz {
						goto nextPacket
					}
					pending.Next(8)
					return fmt.Errorf("adb pull failed: %s", string(pending.Next(sz)))
				default:
					return fmt.Errorf("adb pull unexpected tag %q", tag)
				}
			}
		}
	nextPacket:
	}
}
