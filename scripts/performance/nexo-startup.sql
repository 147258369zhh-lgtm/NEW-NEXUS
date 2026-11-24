INCLUDE PERFETTO MODULE android.startup.startups;

-- "Fully drawn" here is the app/ActivityManager signal, not a SurfaceFlinger present fence.
WITH starts AS (
  SELECT *, LEAD(ts) OVER (ORDER BY ts) AS next_start
  FROM android_startups WHERE package = 'io.github.zhh_lgtm.nexo'
)
SELECT startup_id, startup_type, ROUND(starts.dur / 1e6, 1) AS first_display_ms,
  ROUND((MIN(slice.ts) - starts.ts) / 1e6, 1) AS fully_drawn_signal_ms
FROM starts LEFT JOIN slice ON slice.ts >= starts.ts
  AND slice.ts < MIN(COALESCE(starts.next_start, starts.ts + 8000000000), starts.ts + 8000000000)
  AND slice.name GLOB 'reportFullyDrawn() for {io.github.zhh_lgtm.nexo/*'
GROUP BY startup_id ORDER BY starts.ts;

WITH measured_processes AS (
  -- Early slices can belong to a process named <pre-initialized> in the trace.
  SELECT DISTINCT thread.upid FROM slice JOIN thread_track ON slice.track_id = thread_track.id
  JOIN thread USING (utid)
  WHERE slice.name = 'Nexo/application initialization'
), app_slices AS (
  SELECT slice.name, slice.ts, slice.dur FROM slice JOIN thread_track ON slice.track_id = thread_track.id
  JOIN thread USING (utid) JOIN process USING (upid)
  WHERE (process.name = 'io.github.zhh_lgtm.nexo' OR thread.upid IN measured_processes)
    AND (slice.name GLOB 'Nexo/*' OR (thread.is_main_thread = 1 AND slice.name = 'AndroidOwner:onMeasure'))
  UNION ALL
  SELECT slice.name, slice.ts, slice.dur FROM slice JOIN track ON slice.track_id = track.id
  JOIN process ON process.upid = EXTRACT_ARG(track.dimension_arg_set_id, 'upid')
  WHERE track.type = 'atrace_async_slice' AND slice.name GLOB 'Nexo/*'
    AND (process.name = 'io.github.zhh_lgtm.nexo' OR process.upid IN measured_processes)
)
SELECT name, ROUND(dur / 1e6, 1) AS ms FROM app_slices WHERE dur > 0 ORDER BY ts;
