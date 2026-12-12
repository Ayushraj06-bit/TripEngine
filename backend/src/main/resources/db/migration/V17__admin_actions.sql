-- Every admin write, as it was answered: who, what, the answer, from where, when.
-- Written only by AdminActionLog. No request bodies: the tables an action changes keep its details,
-- and a body could carry what a log must not.
--
-- No foreign key to users: the record outlives the account, and a TRUNCATE of users ... CASCADE
-- must not reach it.
CREATE TABLE admin_actions (
    id          uuid        PRIMARY KEY,
    actor_id    uuid        NOT NULL,
    method      text        NOT NULL,
    path        text        NOT NULL,
    status      integer     NOT NULL,
    ip          text        NOT NULL,
    occurred_at timestamptz NOT NULL
);

CREATE INDEX admin_actions_actor ON admin_actions (actor_id, occurred_at);

-- Append-only, whoever asks: a row can be added, never changed or removed.
CREATE FUNCTION admin_actions_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'admin_actions is append-only';
END
$$;

CREATE TRIGGER admin_actions_no_change
    BEFORE UPDATE OR DELETE ON admin_actions
    FOR EACH ROW EXECUTE FUNCTION admin_actions_append_only();

CREATE TRIGGER admin_actions_no_truncate
    BEFORE TRUNCATE ON admin_actions
    FOR EACH STATEMENT EXECUTE FUNCTION admin_actions_append_only();
