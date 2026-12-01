-- A short text about the user, shown on the profile (nullable: most accounts have none, an empty bio is stored as NULL)
ALTER TABLE users ADD COLUMN IF NOT EXISTS bio VARCHAR(160);
