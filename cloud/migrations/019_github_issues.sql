-- The GitHub account whose assigned issues become tasks (docs/API.md, "Issue di GitHub"). One per account. The
-- tokens, and the code GitHub gives while the person authorizes, are the only secrets this server has to read again:
-- they are sealed with a key that is not in the database (GITHUB_TOKEN_KEY), so a copy of this table opens nothing.
CREATE TABLE github_connections (
 user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
 state text NOT NULL CHECK (state IN ('pending', 'active', 'ended')),
 -- Why it ended, or that the last round of an active one failed. '' when there is nothing to say.
 problem text NOT NULL DEFAULT '',
 -- NULL once it ended: there is nothing left to keep.
 secret bytea,
 user_code text NOT NULL DEFAULT '',
 verification_url text NOT NULL DEFAULT '',
 code_expires_at timestamptz,
 github_id bigint NOT NULL DEFAULT 0,
 login text NOT NULL DEFAULT '',
 -- The GitHub App is installed somewhere this person can see.
 installed boolean NOT NULL DEFAULT false,
 -- Where new issues go. The space is the membership's, as for the grants of a key: leaving it takes it from here.
 membership_id uuid REFERENCES space_memberships(id) ON DELETE SET NULL,
 -- Not a foreign key: one that is no longer in the space counts as none.
 project_id uuid,
 next_at timestamptz NOT NULL DEFAULT now(),
 -- The round in progress, which no other process repeats; it also names it, for one that comes too late.
 claimed_until timestamptz,
 synced_at timestamptz,
 CHECK ((state = 'ended') = (secret IS NULL))
);
CREATE INDEX github_connections_membership ON github_connections(membership_id);

-- The task of each issue, and what both sides last agreed on. It outlives the connection: connecting again goes on
-- from here instead of making every task a second time.
CREATE TABLE github_issues (
 user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 issue_id bigint NOT NULL,
 repo text NOT NULL,
 number integer NOT NULL,
 title text NOT NULL,
 closed boolean NOT NULL,
 -- Not a foreign key: a task deleted here may come back from a device's trash, and its issue must not make another.
 task_id uuid NOT NULL,
 -- The task's revision when only this server had written it: while it is still that one, nobody has touched the task.
 task_revision bigint NOT NULL,
 -- GitHub refused the task's state; asked again only once the task has changed back.
 refused boolean NOT NULL DEFAULT false,
 -- GitHub no longer shows the issue.
 lost boolean NOT NULL DEFAULT false,
 PRIMARY KEY (user_id, issue_id),
 UNIQUE (user_id, task_id)
);
