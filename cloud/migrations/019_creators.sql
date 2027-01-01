-- Who made a note or a task: in a space shared with others a member can move to another space only what they made, its
-- owner anything (docs/API.md, "Chi può fare che cosa"). A deletion keeps it too, so that a record put back is still of who
-- had made it, and not of who put it back.
--
-- NULL is a record whose maker isn't known: one from before this migration in a space shared with others, one an earlier
-- server wrote, or one whose maker deleted their account. Only the owner of its space moves it. In a space with nobody else
-- what is there is its owner's, and so it is written here: it stays theirs if they take it to somebody else's space.
--
-- Nullable columns with no default: PostgreSQL adds them without rewriting the tables, and an earlier server still runs on them.
ALTER TABLE notes ADD COLUMN created_by uuid REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE tasks ADD COLUMN created_by uuid REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE content_tombstones ADD COLUMN created_by uuid REFERENCES users(id) ON DELETE SET NULL;

UPDATE notes r SET created_by=m.user_id FROM space_memberships m
 WHERE m.space_id=r.space_id AND NOT EXISTS (SELECT 1 FROM space_memberships o WHERE o.space_id=m.space_id AND o.user_id<>m.user_id);
UPDATE tasks r SET created_by=m.user_id FROM space_memberships m
 WHERE m.space_id=r.space_id AND NOT EXISTS (SELECT 1 FROM space_memberships o WHERE o.space_id=m.space_id AND o.user_id<>m.user_id);
UPDATE content_tombstones r SET created_by=m.user_id FROM space_memberships m
 WHERE r.kind IN ('note','task') AND m.space_id=r.space_id
   AND NOT EXISTS (SELECT 1 FROM space_memberships o WHERE o.space_id=m.space_id AND o.user_id<>m.user_id);
