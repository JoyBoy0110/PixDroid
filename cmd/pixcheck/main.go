// Command pixcheck runs PixDroid's regression ledger (tests/regressions.json).
//
// Every fixed bug is recorded there with its cause and the expected result. pixcheck replays all of
// them against the real backend binary, with a pretend phone answering the device tools:
//
//	pixcheck run             offline: a scripted mock model, no key needed (checks plumbing, fast paths, tools)
//	pixcheck run --live      also runs scenarios that need a real model (PIXCHECK_API_KEY, _MODEL, _BASE_URL)
//	pixcheck add ...         append a new fix entry to the ledger
//	pixcheck list            print the ledger
package main

import (
	"fmt"
	"os"
)

func main() {
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}
	var err error
	switch os.Args[1] {
	case "run":
		err = cmdRun(os.Args[2:])
	case "add":
		err = cmdAdd(os.Args[2:])
	case "list":
		err = cmdList(os.Args[2:])
	default:
		usage()
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "pixcheck:", err)
		os.Exit(1)
	}
}

func usage() {
	fmt.Fprintln(os.Stderr, `usage:
  pixcheck run  [--ledger tests/regressions.json] [--binary build/pixdroid] [--live] [--only id,id] [--report tests/last-run.md]
  pixcheck add  --id ID --version X.Y.Z --title T --cause C --expect E [--send TEXT --reply-contains A,B --tools-include a --tools-exclude b --no-llm --go-test TestName --selftest name --live]
  pixcheck list`)
}
