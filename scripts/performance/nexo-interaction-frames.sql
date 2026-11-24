-- One observation per Nexo surface frame token (not per layer, not display FPS).
WITH app AS (
  SELECT a.* FROM actual_frame_timeline_slice a JOIN process p USING (upid)
  WHERE p.name = 'io.github.zhh_lgtm.nexo' AND a.surface_frame_token > 0
), frames AS (
  SELECT upid, surface_frame_token,
    CASE WHEN MIN(dur) > 0 THEN MAX(dur) END AS surface_duration_ns,
    MAX(present_type = 'Dropped Frame') AS has_drop,
    MAX(jank_type GLOB '*App Deadline Missed*') AS has_app_miss
  FROM app GROUP BY upid, surface_frame_token
), ranked AS (
  SELECT surface_duration_ns AS ns, ROW_NUMBER() OVER (ORDER BY surface_duration_ns) AS i,
    COUNT(*) OVER () AS n FROM frames WHERE surface_duration_ns IS NOT NULL AND has_drop = 0
)
SELECT (SELECT ns FROM ranked WHERE n >= 30 AND i = (95*n+99)/100) AS p95_surface_ns,
  COUNT(*) AS frame_tokens, COUNT(surface_duration_ns) AS complete_tokens,
  COALESCE(SUM(has_drop), 0) AS tokens_with_drop,
  COALESCE(SUM(has_app_miss), 0) AS tokens_with_app_deadline_miss,
  (SELECT COUNT(*) FROM stats WHERE severity = 'data_loss' AND value > 0) AS loss_counters
FROM frames;
