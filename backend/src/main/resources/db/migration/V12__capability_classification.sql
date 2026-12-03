-- Classifying capabilities (every level, L1 to L8) by channel, segment and entity. The values are reference data
-- that admins maintain; a capability holds any number of each, by code.
create table reference_value (
    id       uuid primary key,
    kind     varchar(20)  not null,
    code     varchar(40)  not null,
    label    varchar(200),
    position integer      not null,
    active   boolean      default true not null,
    constraint uq_reference_value unique (kind, code)
);

insert into reference_value (id, kind, code, label, position, active) values
    ('f78cdf61-f1a0-5627-8766-89c60b23a629', 'CHANNEL', 'PIB', null, 0, true),
    ('9595a887-6cfc-5b9d-acab-efe25674d475', 'CHANNEL', 'TMRW', null, 1, true),
    ('190e526d-53d5-58b7-8970-5329c5f2f80d', 'CHANNEL', 'PBW', null, 2, true),
    ('7a1d288e-c48a-540d-b9a2-d7c248a016c2', 'CHANNEL', 'WSM', null, 3, true),
    ('0490871c-da64-5dbe-bded-17d1397bac7d', 'CHANNEL', 'DBB', null, 4, true),
    ('d1e5bd37-ee68-5418-8e66-ef2ae6085b5b', 'CHANNEL', 'IDB', null, 5, true),
    ('84b2e5a7-8974-5105-b2d7-a3a64b526605', 'SEGMENT', 'M', 'Business Banking Non Bor', 0, true),
    ('8b1d51f2-9dd0-5d78-abc0-f74d213f34d0', 'SEGMENT', 'N', 'Business Banking', 1, true),
    ('5e473622-899c-56d5-a385-c63998d2a58d', 'SEGMENT', 'P', 'PFS Mass', 2, true),
    ('47ba626a-1d95-53bc-9c2c-3d42f630a007', 'SEGMENT', 'Q', 'Multi-national Corporation', 3, true),
    ('d70a50f8-5de8-540a-aa97-22ff668d26a8', 'SEGMENT', 'T', 'PFS Wealth Banking', 4, true),
    ('4c7ebf85-a952-5dc5-b296-4bd92ae1ecde', 'SEGMENT', 'Z', 'Business Banking SE Collection', 5, true),
    ('45df43e8-ed07-5983-8a88-27967032b53d', 'SEGMENT', 'E', 'Private Banking', 6, true),
    ('8b9723ad-78b0-5954-bac9-6cfccbd2caa8', 'SEGMENT', 'B', 'Corporate Banking', 7, true),
    ('9b1b3768-f931-5b86-bae6-31e9b07bcd1b', 'SEGMENT', 'C', 'Commercial Banking', 8, true),
    ('d4cabfb0-ef2e-5d97-9527-be983406441c', 'SEGMENT', 'J', 'Privilege Banking', 9, true),
    ('47d3ffe8-e46d-5e7a-9a15-87e4d0573ef9', 'SEGMENT', 'K', 'Financial Institution', 10, true),
    ('b0dc995d-8761-5883-b1e4-7e0cb2f14f33', 'ENTITY', 'SG', 'Singapore', 0, true),
    ('af41c04c-afb6-569f-93b9-76aa9438cbbb', 'ENTITY', 'MY', 'Malaysia', 1, true),
    ('0ea4a12d-2f35-5947-8141-1f22757c8fdc', 'ENTITY', 'TH', 'Thailand', 2, true),
    ('c37db591-1805-5c20-9b9e-f3d9157fcab8', 'ENTITY', 'ID', 'Indonesia', 3, true),
    ('5a0ffb57-0497-57af-a50c-8c92aa5b1c21', 'ENTITY', 'VN', 'Vietnam', 4, true);

create table capability_channel (
    capability_id uuid        not null references capability (id) on delete cascade,
    code          varchar(40) not null,
    primary key (capability_id, code)
);
create table capability_segment (
    capability_id uuid        not null references capability (id) on delete cascade,
    code          varchar(40) not null,
    primary key (capability_id, code)
);
create table capability_entity (
    capability_id uuid        not null references capability (id) on delete cascade,
    code          varchar(40) not null,
    primary key (capability_id, code)
);
