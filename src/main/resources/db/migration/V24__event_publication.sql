-- Spring Modulith event publication registry (docs/modulith-migration.md, D5 and D33): an event that has
-- @ApplicationModuleListener listeners is stored here in the publisher's transaction and marked complete when a
-- listener finished; incomplete ones are resubmitted. Matches the JPA mapping of spring-modulith-events-jpa 2.0.x
-- (checked by EventPublicationSchemaTest with Hibernate's schema validation).
CREATE TABLE IF NOT EXISTS event_publication
(
    id                     UUID                     NOT NULL,
    listener_id            TEXT                     NOT NULL,
    event_type             TEXT                     NOT NULL,
    serialized_event       TEXT                     NOT NULL,
    publication_date       TIMESTAMP WITH TIME ZONE NOT NULL,
    completion_date        TIMESTAMP WITH TIME ZONE,
    status                 TEXT,
    completion_attempts    INT,
    last_resubmission_date TIMESTAMP WITH TIME ZONE,
    PRIMARY KEY (id)
);

CREATE INDEX IF NOT EXISTS event_publication_serialized_event_hash_idx ON event_publication USING hash (serialized_event);
CREATE INDEX IF NOT EXISTS event_publication_by_completion_date_idx ON event_publication (completion_date);
