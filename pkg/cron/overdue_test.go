package cron

import (
	"testing"
	"time"
)

func TestOverdueOneTimeJobStillFiresAfterARestart(t *testing.T) {
	cs := &CronService{}
	now := time.Now().UnixMilli()
	past := now - 3600_000
	job := &CronJob{Schedule: CronSchedule{Kind: "at", AtMS: &past}}
	if got := cs.nextRunOnLoad(job, now); got == nil || *got != now {
		t.Fatalf("missed reminder not due now: %v", got)
	}
	job.State.LastRunAtMS = &past
	if got := cs.nextRunOnLoad(job, now); got != nil {
		t.Fatalf("a job that already ran fired again: %v", *got)
	}
	every := int64(7200_000)
	ev := &CronJob{Schedule: CronSchedule{Kind: "every", EveryMS: &every}, State: CronJobState{LastRunAtMS: &past}}
	if got := cs.nextRunOnLoad(ev, now); got == nil || *got != past+every {
		t.Fatalf("interval restarted: %v", got)
	}
}
