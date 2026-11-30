-- BE-19: nobody was ever subscribed to the FCM topic "global", so an admin broadcast reached no one while Firebase
-- still answered OK. A broadcast now goes to the push tokens in user_device (see BroadcastDispatcher): it is queued,
-- sent in the background and its outcome is counted here.
ALTER TABLE notification_broadcast
    ADD COLUMN audience          VARCHAR(10),
    ADD COLUMN sent_count        INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN invalidated_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN failed_count      INTEGER NOT NULL DEFAULT 0;

-- the scheduled "casual" push stays off: the admin sends promotions by hand. Flip it in App management to bring it back.
INSERT INTO app_parameters (param_key, param_value, description, created_at, updated_at) VALUES
    ('feature.casual-push.enabled', 'false', 'Scheduled casual push to every device (every 8 hours): true sends it, false keeps it off. Admin broadcasts are not affected', now(), now())
ON CONFLICT (param_key) DO NOTHING;
