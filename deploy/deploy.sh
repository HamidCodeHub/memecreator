#!/usr/bin/env bash
# Deploys memesforlaughs.com from the "release" branch of memecreator and memecreator-fe.
#
# Run by GitHub Actions (.github/workflows/deploy.yml in both repositories) over SSH: the deploy key in
# ~/.ssh/authorized_keys can run only this script. By hand, on the server:
#   bash /srv/memesforlaughs/memecreator/deploy/deploy.sh
# Another branch (for a quick test):  DEPLOY_BRANCH=main bash .../deploy.sh
#
# Steps: take the latest commit of the branch in both repositories, rebuild and restart what changed (up.sh),
# then wait until the site answers. Settings (.env, *.env) and data (/data) are never touched.
# The work is in main(), read in full before it starts, because this file can change during the git step.
set -euo pipefail

main() {
  local branch=${DEPLOY_BRANCH:-release}
  local root=/srv/memesforlaughs

  exec 9>/tmp/memesforlaughs-deploy.lock
  if ! flock -w 1800 9; then
    echo "Another deployment is still running; gave up after 30 minutes." >&2
    exit 1
  fi

  echo "== Code (branch $branch)"
  local repo
  for repo in memecreator memecreator-fe; do
    git -C "$root/$repo" fetch -q origin "$branch"
    git -C "$root/$repo" checkout -q -B "$branch" "origin/$branch"
    echo "$repo: $(git -C "$root/$repo" log --oneline -1)"
  done

  echo "== Build and restart (only what changed)"
  bash "$root/up.sh"

  echo "== Waiting for the site"
  local i code app
  for i in $(seq 1 60); do
    code=$(curl -s -o /dev/null -m 10 -w '%{http_code}' https://memesforlaughs.com/ || true)
    app=$(curl -s -o /dev/null -m 10 -w '%{http_code}' https://memesforlaughs.com/app/ || true)
    if [ "$code" = 200 ] && [ "$app" = 200 ]; then
      echo "memesforlaughs.com is up (home $code, app $app)"
      docker image prune -f >/dev/null 2>&1 || true   # old image layers from earlier builds
      echo "DEPLOY OK"
      return 0
    fi
    sleep 5
  done
  echo "The site did not answer 200 within 5 minutes (home $code, app $app). Last log lines:" >&2
  (cd "$root/memecreator/deploy" && docker compose --env-file .env --env-file aiproxy.env ps \
    && docker compose --env-file .env --env-file aiproxy.env logs --no-color --tail 40 memecreator web) >&2 || true
  exit 1
}

main "$@" 2>&1 | tee -a "$HOME/deploy.log"; exit "${PIPESTATUS[0]}"
