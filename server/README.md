# rtsplays-server — GitHub + Vercel (PHP / FrankenPHP container)

এই ফোল্ডারটাই Vercel project-এর **Root Directory**।
Official পদ্ধতি: FrankenPHP (PHP + Caddy) Docker image-এ প্যাক করে
Vercel Container Function হিসেবে deploy করা হয়।

```
server/
├── Dockerfile        # FrankenPHP image (composer deps -> runtime)
├── Caddyfile         # root = /app/public, PORT env থেকে port নেয়
├── composer.json/lock
├── .vercelignore     # error_log / *.log বাদ
└── public/           # <-- আপনার endpoint ফাইলগুলো এখানে
    ├── index.php     # placeholder router (/, /health)
    ├── health.php    # legacy health endpoint ("OK")
    └── data/ ...     # zip-sync করলে এখানে আসবে
```

## GitHub → Vercel auto-deploy

1. Vercel project: **rtsplays-server** (Root Directory = `server`,
   Framework = container), GitHub repo `mdmukul120/file-manege-`-এর সাথে connected।
2. `main` branch-এ push = **production deploy**;
   অন্য branch (যেমন `arena/**`) = **preview deploy**।
3. `.github/workflows/vercel-deploy.yml` একই কাজ Actions থেকেও করতে পারে —
   এজন্য repo secrets লাগবে: `VERCEL_TOKEN`, `VERCEL_ORG_ID`, `VERCEL_PROJECT_ID`।
   Git integration থাকলে এই token ছাড়াই deploy হবে।

## ZIP link থেকে auto-update

`scripts/sync-zip-source.sh` আপনার **নিজের backup ZIP**-এর direct link
থেকে PHP/data ফাইল `server/public/`-এ sync করে (log আর server-config
বাদ দিয়ে)। চালাতে:

```bash
# locally
SOURCE_ZIP_URL="https://your-host.example/backup.zip" bash scripts/sync-zip-source.sh

# GitHub Actions-এ: Settings > Secrets and variables > Actions > Variables
#   SOURCE_ZIP_URL = আপনার zip-এর direct link
# তারপর Actions > "Deploy PHP server to Vercel" > Run workflow > sync_zip ✓
# প্রতি সোমবার schedule-এও একই sync + deploy হবে।
```

`SYNC_COMMIT_BACK=true` variable দিলে synced ফাইলগুলো branch-এ commit-back
হয়ে GitHub repo-তেই আপডেটেড কোড হিসেবে থাকবে।

## নিজের কোড বসানো

- বৈধভাবে আপনার হাতে থাকা PHP সোর্স `server/public/`-এর নিচে আগের
  path ধরে রাখুন (`data/getData.php`, `check.php`, ...)।
- Secret কোডে/ফাইলে না রেখে Vercel Environment Variables-এ দিন।
- ডিস্কে লেখা state/log Vercel-এ টিকে না (read-only fs) — দরকার হলে
  Supabase/Blob/KV ব্যবহার করুন। Video/HLS ফাইল image-এর ভেতরে না
  রেখে object storage/CDN থেকে serve করুন।
- লাগলে PHP extension যোগ করুন `Dockerfile`-এর base stage-এ, যেমন:
  `RUN install-php-extensions gd curl zip`

## Local test

```bash
cd server
vercel dev --local   # Docker চলতে হবে
curl http://localhost:3000/health.php
curl http://localhost:3000/health
```
