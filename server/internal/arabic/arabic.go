package arabic

import (
	"strings"
	"unicode"
)

// Normalize prepares Arabic (and mixed) titles for search and matching:
// strips diacritics/tatweel/Quranic marks, unifies أ/إ/آ/ٱ→ا, ى/ئ→ي, ة→ه, ؤ→و,
// collapses whitespace, and lowercases. Matches Android's Ar.normalizeSearch.
func Normalize(s string) string {
	var sb strings.Builder
	sb.Grow(len(s))
	lastWasSpace := true
	for _, r := range s {
		if isArabicDiacriticOrTatweel(r) {
			continue
		}
		if unicode.IsSpace(r) {
			if !lastWasSpace {
				sb.WriteByte(' ')
				lastWasSpace = true
			}
			continue
		}
		var mapped rune
		switch r {
		case 'أ', 'إ', 'آ', 'ٱ':
			mapped = 'ا'
		case 'ى', 'ئ':
			mapped = 'ي'
		case 'ة':
			mapped = 'ه'
		case 'ؤ':
			mapped = 'و'
		default:
			mapped = unicode.ToLower(r)
		}
		sb.WriteRune(mapped)
		lastWasSpace = false
	}
	out := sb.String()
	return strings.TrimSuffix(out, " ")
}

func isArabicDiacriticOrTatweel(r rune) bool {
	switch {
	case r == '\u0640', r == '\u0670':
		return true
	case r >= '\u0610' && r <= '\u061A':
		return true
	case r >= '\u064B' && r <= '\u065F':
		return true
	case r >= '\u06D6' && r <= '\u06DC':
		return true
	case r >= '\u06DF' && r <= '\u06E4':
		return true
	case r >= '\u06E7' && r <= '\u06E8':
		return true
	case r >= '\u06EA' && r <= '\u06ED':
		return true
	default:
		return false
	}
}
