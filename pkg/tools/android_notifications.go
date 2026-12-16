package tools

func init() {
	registerCategoryValidator(validateNotificationsParams, "read_notifications")
}

func validateNotificationsParams(action string, args map[string]interface{}) (map[string]interface{}, error) {
	params := make(map[string]interface{})

	if action == "read_notifications" {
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
