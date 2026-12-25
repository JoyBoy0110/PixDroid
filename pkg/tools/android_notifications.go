package tools

func init() {
	registerCategoryValidator(validateNotificationsParams, "read_notifications")
}

func validateNotificationsParams(action string, args map[string]interface{}) (map[string]interface{}, error) {
	params := make(map[string]interface{})

	if action == "read_notifications" {
		// Set by the daily brief (not part of the model's schema) so the phone drops the apps ignored there.
		if v, ok := args["brief"].(bool); ok && v {
			params["brief"] = true
		}
		if v, ok := toInt(args["since_minutes"]); ok && v > 0 {
			params["since_minutes"] = v
		}
		if v, ok := toInt(args["limit"]); ok && v > 0 {
			params["limit"] = v
		}
		if v := toString(args["app"]); v != "" {
			params["app"] = v
		}
	}

	return params, nil
}
