-- This list snapshots the currently visible shortcuts, app icons, and folders
-- in the first Home page, dock, and folders on that page. It is initialized
-- once per One UI database and is the allowlist for all future visible icons.
CREATE TABLE IF NOT EXISTS nemotron_home_visible_ids (id INTEGER PRIMARY KEY);
CREATE TABLE IF NOT EXISTS nemotron_home_policy_state (id INTEGER PRIMARY KEY);
INSERT OR IGNORE INTO nemotron_home_visible_ids
SELECT id FROM item
WHERE hidden=0 AND type IN ('app','deepshortcut','folder')
AND container_id IN (
  SELECT id FROM item_group WHERE type='page' AND id=(
    SELECT id FROM item_group
    WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
    ORDER BY rank,id LIMIT 1
  )
  UNION SELECT id FROM item_group WHERE type='hotseat' AND container_id=1
  UNION SELECT id FROM item WHERE type='folder' AND container_id=(
    SELECT id FROM item_group
    WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
    ORDER BY rank,id LIMIT 1
  )
)
AND NOT EXISTS (SELECT 1 FROM nemotron_home_policy_state WHERE id=1);
INSERT OR IGNORE INTO nemotron_home_policy_state VALUES (1);

-- Remove saved pages after the first page in the root Home workspace.
DELETE FROM item WHERE container_id IN (
  SELECT id FROM item_group
  WHERE type='page'
  AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
  AND id<>(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1)
);
DELETE FROM item_group WHERE type='page'
AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
AND id<>(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1);

-- Keep only the saved first-page icon identities in their original visible
-- areas. This also clears stale app-screen rows; packages are untouched.
DELETE FROM item
WHERE hidden=0 AND type IN ('app','deepshortcut','folder')
AND (
  id NOT IN (SELECT id FROM nemotron_home_visible_ids)
  OR container_id NOT IN (
    SELECT id FROM item_group WHERE type='page' AND id=(
      SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1
    )
    UNION SELECT id FROM item_group WHERE type='hotseat' AND container_id=1
    UNION SELECT id FROM item WHERE type='folder' AND container_id=(
      SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1
    )
  )
);

-- Enforce the saved layout on future package installs and Home refreshes.
CREATE TRIGGER IF NOT EXISTS nemotron_home_one_page_insert
BEFORE INSERT ON item_group
WHEN NEW.type='page'
AND NEW.container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
AND EXISTS (SELECT 1 FROM item_group WHERE type='page' AND container_id=NEW.container_id)
BEGIN SELECT RAISE(IGNORE); END;
CREATE TRIGGER IF NOT EXISTS nemotron_home_one_page_update
BEFORE UPDATE OF type,container_id ON item_group
WHEN NEW.type='page'
AND NEW.container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1)
AND NEW.id<>(SELECT id FROM item_group WHERE type='page' AND container_id=NEW.container_id ORDER BY rank,id LIMIT 1)
BEGIN SELECT RAISE(IGNORE); END;
CREATE TRIGGER IF NOT EXISTS nemotron_home_icon_insert
BEFORE INSERT ON item
WHEN NEW.hidden=0 AND NEW.type IN ('app','deepshortcut','folder')
AND (
  NEW.id NOT IN (SELECT id FROM nemotron_home_visible_ids)
  OR NEW.container_id NOT IN (
    SELECT id FROM item_group WHERE type='page' AND id=(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1)
    UNION SELECT id FROM item_group WHERE type='hotseat' AND container_id=1
    UNION SELECT id FROM item WHERE type='folder' AND container_id=(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1)
  )
)
BEGIN SELECT RAISE(IGNORE); END;
CREATE TRIGGER IF NOT EXISTS nemotron_home_icon_update
BEFORE UPDATE OF type,container_id,hidden ON item
WHEN NEW.hidden=0 AND NEW.type IN ('app','deepshortcut','folder')
AND (
  NEW.id NOT IN (SELECT id FROM nemotron_home_visible_ids)
  OR NEW.container_id NOT IN (
    SELECT id FROM item_group WHERE type='page' AND id=(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1)
    UNION SELECT id FROM item_group WHERE type='hotseat' AND container_id=1
    UNION SELECT id FROM item WHERE type='folder' AND container_id=(SELECT id FROM item_group WHERE type='page' AND container_id=(SELECT id FROM item_group WHERE type='workspace' AND container_id=1 LIMIT 1) ORDER BY rank,id LIMIT 1)
  )
)
BEGIN SELECT RAISE(IGNORE); END;
