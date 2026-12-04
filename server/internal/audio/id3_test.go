package audio

import (
	"bytes"
	"testing"
)

func TestID3v23TagHeaderAndFrames(t *testing.T) {
	tag := ID3v23Tag("قرآن الفجر 2026-12-05", "قرآن الفجر", DefaultArtist, "2026")
	if len(tag) < 40 {
		t.Fatalf("tag unexpectedly short: %d bytes", len(tag))
	}
	if string(tag[:3]) != "ID3" {
		t.Fatalf("expected ID3 magic, got %q", string(tag[:3]))
	}
	if tag[3] != 3 || tag[4] != 0 || tag[5] != 0 {
		t.Fatalf("expected ID3v2.3.0 flags 0, got %v", tag[3:6])
	}
	syncSafeSize := int(tag[6])<<21 | int(tag[7])<<14 | int(tag[8])<<7 | int(tag[9])
	if syncSafeSize != len(tag)-10 {
		t.Fatalf("sync-safe size %d != actual body %d", syncSafeSize, len(tag)-10)
	}
	for _, id := range []string{"TIT2", "TALB", "TPE1", "TYER"} {
		if !bytes.Contains(tag, []byte(id)) {
			t.Errorf("missing expected frame %s", id)
		}
	}
}
