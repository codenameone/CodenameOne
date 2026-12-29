-- What a technician's phone needs of the planner policy to clock time without a
-- network. The rest of the policy is not sent to phones.

CREATE TABLE clock_rules (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    time_rounding_minutes INTEGER NOT NULL,
    auto_clock_out_hours INTEGER NOT NULL
);

INSERT INTO clock_rules (id, time_rounding_minutes, auto_clock_out_hours)
SELECT id, time_rounding_minutes, auto_clock_out_hours FROM planner_policy;
