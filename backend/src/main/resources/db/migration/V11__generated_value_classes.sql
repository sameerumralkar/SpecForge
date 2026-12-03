-- How a project's generated value classes look: a class-name suffix (OrderVO), their package (vo), and whether
-- they are classes with getters and setters or Java records.
ALTER TABLE project ADD COLUMN dto_suffix VARCHAR(30);
ALTER TABLE project ADD COLUMN dto_package VARCHAR(60);
ALTER TABLE project ADD COLUMN dto_style VARCHAR(10) DEFAULT 'CLASS' NOT NULL;
