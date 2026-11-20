-- Add customer_activity view: extends customer_dues with last_activity date
CREATE VIEW IF NOT EXISTS customer_activity AS
SELECT cdv._id, cdv.name, cdv.address, cdv.due,
COALESCE(MAX(t.date), '') AS last_activity
FROM customer_dues cdv
LEFT JOIN (
SELECT c_id, date FROM purchases
UNION ALL
SELECT c_id, date FROM credits
) t ON cdv._id = t.c_id
GROUP BY cdv._id
;
