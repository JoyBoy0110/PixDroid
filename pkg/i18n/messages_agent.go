package i18n

func init() {
	register("en", map[string]string{
		"agent.migration_notice":         "USER.md found. User management has migrated to a new format (users.json).\nAsk in chat to migrate, or update manually.\n\nFor manual update, create ~/.pixdroid/data/users.json in this format:\n```json\n{\n  \"users\": [{\n    \"name\": \"Your Name\",\n    \"channels\": { \"websocket\": [\"default\"] },\n    \"memo\": [\"Preferred language: English\"]\n  }]\n}\n```",
		"agent.context_window_warning":   "⚠️ Context window exceeded. Compressing history and retrying...",
		"agent.memory_threshold_warning": "⚠️ Memory threshold reached. Optimizing conversation history...",
		"agent.rate_limited":             "Rate limited: %s. Please try again later.",
		"agent.rate_limited_tool":        "Rate limited: %s",
		"agent.err_tokens":               "Token limit reached. Switch model.",
		"agent.err_key":                  "API key rejected. Check the model's key.",
		"agent.err_down":                 "Model not responding. Switch model.",
		"agent.err_generic":              "Model error. Try again or switch model.",
		"agent.err_vision":               "The vision models could not read the picture: %s. Check them in Preferences > Assistant > Vision model.",
		"agent.events_one":               "You have 1 event:",
		"agent.events_many":              "You have %d events:",
		"agent.steps_done":               "Done: %d of %d.",
		"agent.series_added":             "Added %d events: %s, %s to %s.",
		"agent.steps_partial":            "%d of %d steps done.",
		"agent.steps_not_done":           "Not done: %s.",
		"agent.steps_more":               "and %d more",
		"agent.steps_no_model":           "No model was free to continue, so something may still be left to do.",
		"agent.steps_max_rounds":         "I stopped after %d rounds, so something may still be left to do.",
	})

	register("ja", map[string]string{
		"agent.migration_notice":         "USER.md が見つかりました。ユーザー管理が新しい形式（users.json）に変わりました。\nチャットで移行を依頼するか、手動で更新してください。\n\n手動更新の場合、以下の形式で ~/.pixdroid/data/users.json を作成:\n```json\n{\n  \"users\": [{\n    \"name\": \"あなたの名前\",\n    \"channels\": { \"websocket\": [\"default\"] },\n    \"memo\": [\"Preferred language: Japanese\"]\n  }]\n}\n```",
		"agent.context_window_warning":   "⚠️ コンテキストウィンドウの上限を超えました。履歴を圧縮してリトライしています...",
		"agent.memory_threshold_warning": "⚠️ メモリしきい値に達しました。会話履歴を最適化しています...",
		"agent.rate_limited":             "レート制限中: %s。しばらくしてからお試しください。",
		"agent.rate_limited_tool":        "レート制限中: %s",
		"agent.err_tokens":               "トークン上限です。モデルを切り替えてください。",
		"agent.err_key":                  "API キーが拒否されました。キーを確認してください。",
		"agent.err_down":                 "モデルが応答しません。モデルを切り替えてください。",
		"agent.err_generic":              "モデルエラー。再試行するかモデルを切り替えてください。",
		"agent.err_vision":               "画像を読み取れませんでした: %s。設定 > アシスタント > ビジョンモデルを確認してください。",
		"agent.events_one":               "予定が 1 件あります:",
		"agent.events_many":              "予定が %d 件あります:",
		"agent.steps_done":               "完了: %d/%d 件。",
		"agent.series_added":             "予定を %d 件追加しました: %s、%s〜%s。",
		"agent.steps_partial":            "%d/%d ステップ完了。",
		"agent.steps_not_done":           "未完了: %s。",
		"agent.steps_more":               "ほか %d 件",
		"agent.steps_no_model":           "続きを担当できるモデルがなかったため、未完了の作業が残っている可能性があります。",
		"agent.steps_max_rounds":         "%d 回で中断したため、未完了の作業が残っている可能性があります。",
	})
}
