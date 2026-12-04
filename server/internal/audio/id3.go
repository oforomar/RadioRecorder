package audio

import (
	"bytes"
	"encoding/binary"
	"unicode/utf16"
)

const DefaultArtist = "إذاعة القرآن الكريم"

// ID3v23Tag builds a minimal ID3v2.3 tag with UTF-16LE (BOM) text frames matching
// the Android app's Id3.tag() implementation byte-for-byte.
func ID3v23Tag(title, album, artist, year string) []byte {
	var frames bytes.Buffer
	writeTextFrame := func(id, value string) {
		units := utf16.Encode([]rune(value))
		body := make([]byte, 3+len(units)*2)
		body[0] = 1 // UTF-16 with BOM
		body[1] = 0xFF
		body[2] = 0xFE
		for i, u := range units {
			binary.LittleEndian.PutUint16(body[3+i*2:], u)
		}
		frames.WriteString(id)
		var sizeBuf [4]byte
		binary.BigEndian.PutUint32(sizeBuf[:], uint32(len(body)))
		frames.Write(sizeBuf[:])
		frames.Write([]byte{0, 0}) // flags
		frames.Write(body)
	}

	writeTextFrame("TIT2", title)
	writeTextFrame("TALB", album)
	writeTextFrame("TPE1", artist)
	writeTextFrame("TYER", year)

	f := frames.Bytes()
	out := make([]byte, 10+len(f))
	out[0], out[1], out[2] = 'I', 'D', '3'
	out[3], out[4], out[5] = 3, 0, 0 // v2.3.0, flags=0
	sz := len(f)
	out[6] = byte((sz >> 21) & 0x7F)
	out[7] = byte((sz >> 14) & 0x7F)
	out[8] = byte((sz >> 7) & 0x7F)
	out[9] = byte(sz & 0x7F)
	copy(out[10:], f)
	return out
}
