-- Ages and runtimes are in minutes, relative to one transaction clock.
DO $$
DECLARE
    sample record;
    new_id bigint;
    queued_at timestamptz;
    started_at timestamptz;
    latest_at timestamptz;
    inserted integer := 0;
BEGIN
    FOR sample IN SELECT * FROM (VALUES
        ('offshore', 'Offshore turbine fatigue',      'COMPLETED', 6200, 220),
        ('seismic',  'Seismic wave propagation',      'FAILED',    4800,  80),
        ('cooling',  'GPU cold plate thermal sweep',  'COMPLETED', 3400,  72),
        ('mesh',     'Rotor mesh refinement',         'FAILED',    2100,   0),
        ('drag',     'Airfoil drag at Mach 0.8',      'COMPLETED', 1800,  45),
        ('crash',    'Side impact crash simulation',  'COMPLETED', 1200, 120),
        ('battery',  'Battery pack heat transfer',    'COMPLETED', 1020,  65),
        ('weather',  'Regional weather ensemble',     'FAILED',     870, 105),
        ('dock',     'Ligand docking batch 04',       'COMPLETED',  740,  90),
        ('bridge',   'Bridge modal analysis',         'COMPLETED',  650,  36),
        ('pump',     'Pump cavitation model',         'COMPLETED',  500,  43),
        ('stress',   'Wing spar stress analysis',     'COMPLETED',  380,  57),
        ('wake',     'Wind farm wake interaction',    'RUNNING',    300,   0),
        ('lidar',    'LiDAR segmentation training',   'RUNNING',    240,   0),
        ('plume',    'Exhaust plume dispersion',      'FAILED',     190,  60),
        ('optics',   'Lens ray tracing sweep',        'COMPLETED',  135,  23),
        ('gear',     'Gear contact fatigue',          'RUNNING',    100,   0),
        ('beam',     'Beam topology optimization',    'RUNNING',     72,   0),
        ('flow',     'Compressor flow validation',    'FAILED',      48,   0),
        ('noise',    'Cabin acoustic response',       'RUNNING',     25,   0),
        ('weld',     'Weld distortion prediction',    'PENDING',     18,   0),
        ('radar',    'Radar cross section sweep',     'PENDING',     12,   0),
        ('solar',    'Solar irradiance forecast',     'PENDING',      6,   0),
        ('rail',     'Rail vibration analysis',       'PENDING',      2,   0)
    ) AS data(key, title, state, age_minutes, runtime_minutes)
    LOOP
        latest_at := now() - make_interval(mins => sample.age_minutes);
        started_at := latest_at - make_interval(mins => sample.runtime_minutes);
        queued_at := CASE WHEN sample.state = 'PENDING' THEN latest_at
                          ELSE started_at - interval '5 minutes' END;

        INSERT INTO jobs (sample_key, name, created_at, updated_at)
        VALUES (sample.key, '[Sample] ' || sample.title, queued_at, latest_at)
        ON CONFLICT (sample_key) WHERE sample_key IS NOT NULL DO NOTHING
        RETURNING id INTO new_id;
        IF NOT FOUND THEN CONTINUE; END IF;

        INSERT INTO job_statuses (job_id, status_type, timestamp)
        VALUES (new_id, 'PENDING', queued_at);
        IF sample.runtime_minutes > 0 THEN
            INSERT INTO job_statuses (job_id, status_type, timestamp)
            VALUES (new_id, 'RUNNING', started_at);
        END IF;
        IF sample.state <> 'PENDING' THEN
            INSERT INTO job_statuses (job_id, status_type, timestamp)
            VALUES (new_id, sample.state, latest_at);
        END IF;
        inserted := inserted + 1;
    END LOOP;
    RAISE NOTICE 'Added % sample jobs', inserted;
END $$;
