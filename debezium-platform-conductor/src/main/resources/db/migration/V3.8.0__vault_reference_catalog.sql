-- The vault becomes a catalog of references to an external secret store (DDD-67).
-- A record keeps where the credentials are and the names of their keys, never a value.

alter table if exists vault
    add column if not exists path varchar(255);

alter table if exists vault
    add column if not exists design_time_path varchar(255);

alter table if exists vault
    drop column if exists plaintext;

-- Values stored so far are removed. A record that existed before has no path: it must be
-- completed through the API before a reference can use it.
update vault set items = '[]'::jsonb;
