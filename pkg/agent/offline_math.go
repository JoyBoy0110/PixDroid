package agent

import (
	"math"
	"regexp"
	"strconv"
	"strings"
)

// Local calculator: "what is 15% of 240", "12 times 7", "sqrt of 144", "כמה זה 5 ועוד 3".
// It only answers when the whole sentence is arithmetic, so conversation never reaches it.

var (
	reMathLead   = regexp.MustCompile(`^(?:what is|what's|whats|how much is|how much|calculate|calc|compute|solve|tell me|כמה זה|כמה הם|כמה יוצא|כמה|חשב|תחשב|מה זה|מה התוצאה של|מה)\s+`)
	reMathTail   = regexp.MustCompile(`\s*(?:equals?|=|is equal to|שווה)$`)
	rePercentOf  = regexp.MustCompile(`(\d+(?:\.\d+)?)\s*(?:%|percent|אחוז(?:ים)?)\s*(?:of|מ-?)\s*`)
	reSqrt       = regexp.MustCompile(`(?:square root of|sqrt of|sqrt|שורש(?: של)?)\s*(\d+(?:\.\d+)?)`)
	reMathTokens = regexp.MustCompile(`^[0-9.+\-*/^() ]+$`)
	reTimesX     = regexp.MustCompile(`(\d)\s*x\s*(\d)`)
)

var mathWords = strings.NewReplacer(
	" plus ", " + ", " ועוד ", " + ", " פלוס ", " + ",
	" minus ", " - ", " פחות ", " - ", " מינוס ", " - ",
	" times ", " * ", " multiplied by ", " * ", " כפול ", " * ", "×", " * ", "·", " * ",
	" divided by ", " / ", " over ", " / ", " חלקי ", " / ", "÷", " / ",
	" to the power of ", " ^ ", " in the power of ", " ^ ", " בחזקת ", " ^ ",
	" squared", " ^ 2", " cubed", " ^ 3", " בריבוע", " ^ 2",
)

// parseMath returns the answer text for an arithmetic sentence.
func parseMath(t string) (string, bool) {
	s := strings.TrimSpace(t)
	for reMathLead.MatchString(s) {
		s = reMathLead.ReplaceAllString(s, "")
	}
	s = strings.TrimSpace(reMathTail.ReplaceAllString(s, ""))
	if s == "" || strings.ContainsAny(s, "{}[]") {
		return "", false
	}
	s = " " + s + " "
	s = rePercentOf.ReplaceAllString(s, "($1/100)*")
	s = reSqrt.ReplaceAllStringFunc(s, func(m string) string {
		d := reSqrt.FindStringSubmatch(m)[1]
		v, _ := strconv.ParseFloat(d, 64)
		return " " + strconv.FormatFloat(math.Sqrt(v), 'f', 10, 64) + " "
	})
	s = reTimesX.ReplaceAllString(s, "$1*$2")
	s = mathWords.Replace(s)
	s = strings.TrimSpace(s)
	if !reMathTokens.MatchString(s) || !strings.ContainsAny(s, "0123456789") {
		return "", false
	}
	if !strings.ContainsAny(strings.TrimPrefix(s, "-"), "+-*/^") && !strings.Contains(t, "sqrt") &&
		!strings.Contains(t, "square root") && !strings.Contains(t, "שורש") {
		return "", false // a bare number is not a calculation
	}
	p := &mathParser{s: strings.ReplaceAll(s, " ", "")}
	v, ok := p.expr()
	if !ok || p.i != len(p.s) || math.IsNaN(v) || math.IsInf(v, 0) || math.Abs(v) > 1e15 {
		return "", false
	}
	v = math.Round(v*1e8) / 1e8
	return strconv.FormatFloat(v, 'f', -1, 64), true
}

type mathParser struct {
	s string
	i int
}

func (p *mathParser) peek() byte {
	if p.i < len(p.s) {
		return p.s[p.i]
	}
	return 0
}

func (p *mathParser) expr() (float64, bool) {
	v, ok := p.term()
	for ok && (p.peek() == '+' || p.peek() == '-') {
		op := p.peek()
		p.i++
		r, ok2 := p.term()
		if !ok2 {
			return 0, false
		}
		if op == '+' {
			v += r
		} else {
			v -= r
		}
	}
	return v, ok
}

func (p *mathParser) term() (float64, bool) {
	v, ok := p.power()
	for ok && (p.peek() == '*' || p.peek() == '/') {
		op := p.peek()
		p.i++
		r, ok2 := p.power()
		if !ok2 {
			return 0, false
		}
		if op == '*' {
			v *= r
		} else {
			if r == 0 {
				return 0, false
			}
			v /= r
		}
	}
	return v, ok
}

func (p *mathParser) power() (float64, bool) {
	b, ok := p.unary()
	if ok && p.peek() == '^' {
		p.i++
		e, ok2 := p.power()
		if !ok2 {
			return 0, false
		}
		return math.Pow(b, e), true
	}
	return b, ok
}

func (p *mathParser) unary() (float64, bool) {
	if p.peek() == '-' {
		p.i++
		v, ok := p.unary()
		return -v, ok
	}
	return p.atom()
}

func (p *mathParser) atom() (float64, bool) {
	if p.peek() == '(' {
		p.i++
		v, ok := p.expr()
		if !ok || p.peek() != ')' {
			return 0, false
		}
		p.i++
		return v, true
	}
	start := p.i
	for p.i < len(p.s) && (p.s[p.i] >= '0' && p.s[p.i] <= '9' || p.s[p.i] == '.') {
		p.i++
	}
	if start == p.i {
		return 0, false
	}
	v, err := strconv.ParseFloat(p.s[start:p.i], 64)
	return v, err == nil
}
