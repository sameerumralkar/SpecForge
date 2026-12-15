-- Classifying capabilities (every level, L1 to L8) by channel, segment and entity. The values are reference data that
-- admins maintain; a capability holds any number of each, by code.
create table reference_value (
    id       raw(16) primary key,
    kind     varchar2(20 char)  not null,
    code     varchar2(40 char)  not null,
    label    varchar2(200 char),
    position number(10)         not null,
    active   number(1) default 1 not null check (active in (0, 1)),
    constraint uq_reference_value unique (kind, code)
);

insert into reference_value (id, kind, code, label, position, active) values (hextoraw('F78CDF61F1A05627876689C60B23A629'), 'CHANNEL', 'PIB', null, 0, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('9595A8876CFC5B9DACABEFE25674D475'), 'CHANNEL', 'TMRW', null, 1, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('190E526D53D558B789705329C5F2F80D'), 'CHANNEL', 'PBW', null, 2, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('7A1D288EC48A540DB9A2D7C248A016C2'), 'CHANNEL', 'WSM', null, 3, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('0490871CDA645DBEBDED17D1397BAC7D'), 'CHANNEL', 'DBB', null, 4, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('D1E5BD37EE6854188E66EF2AE6085B5B'), 'CHANNEL', 'IDB', null, 5, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('84B2E5A789745105B2D7A3A64B526605'), 'SEGMENT', 'M', 'Business Banking Non Bor', 0, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('8B1D51F29DD05D78ABC0F74D213F34D0'), 'SEGMENT', 'N', 'Business Banking', 1, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('5E473622899C56D5A385C63998D2A58D'), 'SEGMENT', 'P', 'PFS Mass', 2, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('47BA626A1D9553BC9C2C3D42F630A007'), 'SEGMENT', 'Q', 'Multi-national Corporation', 3, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('D70A50F85DE8540AAA9722FF668D26A8'), 'SEGMENT', 'T', 'PFS Wealth Banking', 4, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('4C7EBF85A9525DC5B2964BD92AE1ECDE'), 'SEGMENT', 'Z', 'Business Banking SE Collection', 5, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('45DF43E8ED0759838A8827967032B53D'), 'SEGMENT', 'E', 'Private Banking', 6, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('8B9723AD78B05954BAC96CFCCBD2CAA8'), 'SEGMENT', 'B', 'Corporate Banking', 7, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('9B1B3768F9315B86BAE631E9B07BCD1B'), 'SEGMENT', 'C', 'Commercial Banking', 8, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('D4CABFB0EF2E5D979527BE983406441C'), 'SEGMENT', 'J', 'Privilege Banking', 9, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('47D3FFE8E46D5E7A9A1587E4D0573EF9'), 'SEGMENT', 'K', 'Financial Institution', 10, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('B0DC995D87615883B1E47E0CB2F14F33'), 'ENTITY', 'SG', 'Singapore', 0, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('AF41C04CAFB6569F93B976AA9438CBBB'), 'ENTITY', 'MY', 'Malaysia', 1, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('0EA4A12D2F35594781411F22757C8FDC'), 'ENTITY', 'TH', 'Thailand', 2, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('C37DB59118055C209B9EF3D9157FCAB8'), 'ENTITY', 'ID', 'Indonesia', 3, 1);
insert into reference_value (id, kind, code, label, position, active) values (hextoraw('5A0FFB57049757AFA50C8C92AA5B1C21'), 'ENTITY', 'VN', 'Vietnam', 4, 1);

create table capability_channel (
    capability_id raw(16)           not null references capability (id) on delete cascade,
    code          varchar2(40 char) not null,
    primary key (capability_id, code)
);
create table capability_segment (
    capability_id raw(16)           not null references capability (id) on delete cascade,
    code          varchar2(40 char) not null,
    primary key (capability_id, code)
);
create table capability_entity (
    capability_id raw(16)           not null references capability (id) on delete cascade,
    code          varchar2(40 char) not null,
    primary key (capability_id, code)
);
