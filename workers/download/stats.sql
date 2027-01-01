SELECT toDate(timestamp) AS day, blob2 AS version, blob3 AS source, sum(_sample_interval) AS downloads
FROM downloads
WHERE blob1 = 'cabosolto.apk'
GROUP BY day, version, source
ORDER BY day DESC, downloads DESC
FORMAT JSON
