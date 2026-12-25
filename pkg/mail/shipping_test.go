package mail

import (
	"net"
	"testing"
	"time"

	"github.com/JoyBoy0110/pixdroid/pkg/config"
)

func TestShippingReadsWholeMails(t *testing.T) {
	a, b := net.Pipe()
	defer a.Close()
	go fakeIMAP(t, b)
	_ = a.SetDeadline(time.Now().Add(5 * time.Second))
	got, err := shippingOver(a, config.EmailConfig{Username: "me@example.com", Password: "p"}, time.Now(), 1)
	if err != nil || len(got) != 1 || got[0].UID != 7 || got[0].Subject != "Sale" {
		t.Fatalf("%v %+v", err, got)
	}
}
