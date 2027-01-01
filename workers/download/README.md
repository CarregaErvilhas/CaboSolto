# download

The Cloudflare Worker behind `download.ocarroeletrico.com`. It counts each download of the Android app and redirects to the signed file, which stays in the GitHub release.

| Address | Goes to |
| --- | --- |
| `/cabosolto.apk` | the newest release (the site's button) |
| `/cabosolto-X.Y.Z.apk` | that version (the app's updates) |

Anything else is a `404`. Apps already installed have these addresses in them: they have to keep working.

It has no dependencies and no build. The app looks for new versions on GitHub, not here, so that what is counted is downloads only.

## What is counted

One data point per download in the `downloads` dataset of Workers Analytics Engine, kept by Cloudflare for three months: the time, the file (`blob1`), the version asked for or `latest` (`blob2`), `app`, `browser` or `other` (`blob3`) and the country (`blob4`). Never the IP address or the User-Agent, and the log of each request is off for the same reason. The site's privacy page says this: change them together.

It counts downloads that start, not installs. `HEAD` and the rest of an interrupted download don't count. Downloads straight from GitHub, the updates of apps up to 0.8.0 among them, are only in the release's own `download_count`.

With the `cf` CLI signed in:

```sh
npm run stats
```

It prints [`stats.sql`](stats.sql): downloads by day, version and source. New ones take a minute or two to show.

## Test

```sh
npm test
```

## Deploy

From this folder, signed in to Cloudflare:

```sh
npx wrangler@4.177.0 deploy
```

The first deploy creates the domain, its DNS record and its certificate. To deploy on merge instead, connect the repository in the Worker's *Settings → Builds*: production branch `main`, root directory `/workers/download`, no build command, and the command above to deploy.
