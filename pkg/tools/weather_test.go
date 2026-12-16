package tools

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func newTestWeather(t *testing.T) (*WeatherTool, func()) {
	mux := http.NewServeMux()
	mux.HandleFunc("/forecast", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("latitude") != "32.0800" {
			http.Error(w, "bad lat", 400)
			return
		}
		_, _ = w.Write([]byte(`{"current":{"temperature_2m":21.4,"apparent_temperature":20.1,"weather_code":2,"wind_speed_10m":12},
			"daily":{"weather_code":[61],"temperature_2m_max":[24.2],"temperature_2m_min":[16.8],"precipitation_probability_max":[70]}}`))
	})
	mux.HandleFunc("/geo", func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("name") == "Nowhere" {
			_, _ = w.Write([]byte(`{}`))
			return
		}
		_, _ = w.Write([]byte(`{"results":[{"name":"Tel Aviv","country":"Israel","latitude":32.08,"longitude":34.78}]}`))
	})
	srv := httptest.NewServer(mux)
	tool := NewWeatherTool()
	tool.baseURL = srv.URL + "/forecast"
	tool.geocodingURL = srv.URL + "/geo"
	return tool, srv.Close
}

func TestWeatherTool_Coordinates(t *testing.T) {
	tool, done := newTestWeather(t)
	defer done()
	res := tool.Execute(context.Background(), map[string]interface{}{"latitude": 32.08, "longitude": 34.78})
	if res.IsError {
		t.Fatalf("unexpected error: %s", res.ForLLM)
	}
	for _, want := range []string{"21°C", "light rain", "high 24°C", "low 17°C", "70%"} {
		if !strings.Contains(res.ForLLM, want) {
			t.Errorf("result missing %q: %s", want, res.ForLLM)
		}
	}
}

func TestWeatherTool_CityAndErrors(t *testing.T) {
	tool, done := newTestWeather(t)
	defer done()
	res := tool.Execute(context.Background(), map[string]interface{}{"city": "Tel Aviv"})
	if res.IsError || !strings.Contains(res.ForLLM, "Tel Aviv, Israel") {
		t.Fatalf("city lookup failed: %+v", res)
	}
	if !tool.Execute(context.Background(), map[string]interface{}{"city": "Nowhere"}).IsError {
		t.Error("unknown city should error")
	}
	if !tool.Execute(context.Background(), map[string]interface{}{}).IsError {
		t.Error("missing arguments should error")
	}
	if !tool.Execute(context.Background(), map[string]interface{}{"latitude": 95.0, "longitude": 0.0}).IsError {
		t.Error("out-of-range coordinates should error")
	}
}
