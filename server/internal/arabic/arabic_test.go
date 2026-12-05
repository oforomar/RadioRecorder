package arabic

import "testing"

func TestNormalize(t *testing.T) {
	cases := []struct {
		name string
		in   string
		want string
	}{
		{
			name: "diacritics and alef variants",
			in:   "قُرْآنُ الفَجْرِ",
			want: "قران الفجر",
		},
		{
			name: "hamza taa marbuta yaa and waw",
			in:   "إذاعة  القرآن   المُؤَمَّلَة على مائدة",
			want: "اذاعه القران المومله علي مايده",
		},
		{
			name: "tatweel and superscript alef and quranic marks",
			in:   "  اقـــرؤا\u0670 القُرْءَان\u06D6 الكَرِيم\u06E1  ",
			want: "اقروا القرءان الكريم",
		},
		{
			name: "mixed english and spaces",
			in:   "  FM  98.2  Test  ",
			want: "fm 98.2 test",
		},
		{
			name: "empty and whitespace only",
			in:   "   \t\n  ",
			want: "",
		},
	}

	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := Normalize(tc.in); got != tc.want {
				t.Fatalf("Normalize(%q) = %q, want %q", tc.in, got, tc.want)
			}
		})
	}
}
