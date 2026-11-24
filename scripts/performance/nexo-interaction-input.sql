INCLUDE PERFETTO MODULE android.input;

-- Do not substitute a later non-dropped frame for the associated frame. Require
-- Nexo recipient, a non-speculative association and an unambiguous SF present.
WITH surface AS (
  SELECT a.upid, a.surface_frame_token, MIN(a.display_frame_token) AS token
  FROM actual_frame_timeline_slice a JOIN process p USING (upid)
  WHERE p.name = 'io.github.zhh_lgtm.nexo' AND a.surface_frame_token > 0
  GROUP BY a.upid, a.surface_frame_token
  HAVING MIN(CASE WHEN a.display_frame_token > 0 AND a.dur > 0 AND
    a.present_type IN ('Early Present','On-time Present','Late Present') THEN 1 ELSE 0 END) = 1
    AND COUNT(DISTINCT a.display_frame_token) = 1
), display AS (
  SELECT a.display_frame_token, MIN(a.ts + a.dur) AS present_ns
  FROM actual_frame_timeline_slice a JOIN process p USING (upid)
  WHERE p.name IN ('surfaceflinger','/system/bin/surfaceflinger') AND a.surface_frame_token IS NULL
    AND a.dur > 0 AND a.present_type IN ('Early Present','On-time Present','Late Present')
  GROUP BY a.display_frame_token HAVING COUNT(*) = 1
)
SELECT e.input_event_id, e.event_action, e.read_time AS read_ns,
  CASE WHEN COUNT(*) = 1 AND MIN(e.is_speculative_frame) = 0 AND d.present_ns >= e.read_time
    THEN d.present_ns - e.read_time END AS input_to_present_ns
FROM android_input_events e
LEFT JOIN surface s ON s.upid = e.upid AND s.surface_frame_token = e.frame_id
LEFT JOIN display d ON d.display_frame_token = s.token
WHERE e.process_name = 'io.github.zhh_lgtm.nexo'
GROUP BY e.upid, e.input_event_id, e.read_time, e.event_action
ORDER BY e.read_time;
