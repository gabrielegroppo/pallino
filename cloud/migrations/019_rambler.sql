-- Rambler (docs/API.md, "Rambler"): the account's own key for the AI service that reads its texts. It is kept sealed
-- with a secret that is not in the database (AI_SECRET_FILE), so a copy of this table opens nothing; ending is all
-- anyone is shown of it. One for each account.
CREATE TABLE ai_keys (
 user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
 service text NOT NULL CHECK (service IN ('google', 'mistral')),
 sealed bytea NOT NULL,
 ending text NOT NULL CHECK (length(ending) = 4),
 updated_at timestamptz NOT NULL DEFAULT now()
);

-- Whether an API key may use Rambler, which spends what the account has with that service: off for every key there is,
-- until its account turns it on.
ALTER TABLE api_keys ADD COLUMN rambler boolean NOT NULL DEFAULT false;
