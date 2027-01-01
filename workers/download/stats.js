// Prints the downloads by day, version and source: `npm run stats`, with the cf CLI signed in.
import { execFileSync } from 'node:child_process';
import { join } from 'node:path';

const out = execFileSync('cf', ['analytics-engine', 'sql', 'query', '--file', join(import.meta.dirname, 'stats.sql')], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'inherit'] });
console.table(JSON.parse(out).data.map((r) => ({ ...r, downloads: Number(r.downloads) })));
