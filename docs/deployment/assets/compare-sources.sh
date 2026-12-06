#!/usr/bin/env bash
# Compare two public download endpoints from the machine that will install.
# Only probes; never edits package manager configuration.
set -euo pipefail
if [[ $# != 4 ]]; then
    echo 'Usage: bash compare-sources.sh LABEL1 URL1 LABEL2 URL2' >&2
    exit 2
fi
labels=("$1" "$3")
urls=("$2" "$4")
[[ "${labels[0]}" != "${labels[1]}" ]] || { echo 'Use distinct labels.' >&2; exit 2; }
for index in 0 1; do
    [[ "${labels[$index]}" =~ ^[A-Za-z0-9_-]+$ ]] || { echo 'Invalid label.' >&2; exit 2; }
    [[ "${urls[$index]}" == https://* ]] || { echo 'Probe URLs must use HTTPS.' >&2; exit 2; }
done
expected=${COMPARE_SHA256:-}
[[ -z "$expected" || "$expected" =~ ^[a-f0-9]{64}$ ]] || { echo 'Invalid COMPARE_SHA256.' >&2; exit 2; }
probe_dir=$(mktemp -d "${TMPDIR:-/tmp}/dsh-source-probe.XXXXXX")
trap 'rm -f "$probe_dir"/sample-* "$probe_dir/results"; rmdir "$probe_dir"' EXIT
: > "$probe_dir/results"
printf 'source\tround\thttp\tbytes\tseconds\tbytes_per_second\tvalid\tsha256\n'
for round in 1 2; do
    order=(0 1)
    [[ "$round" == 1 ]] || order=(1 0)
    for index in "${order[@]}"; do
        file="$probe_dir/sample-$index-$round"
        rc=0
        metrics=$(curl --fail --location --silent --show-error \
            --connect-timeout 5 --max-time 15 --max-filesize 8388608 \
            --output "$file" \
            --write-out $'%{http_code}\t%{size_download}\t%{time_total}\t%{speed_download}' \
            "${urls[$index]}") || rc=$?
        IFS=$'\t' read -r code bytes seconds speed <<< "$metrics"
        valid=no
        digest=-
        if [[ "$rc" == 0 && "$code" == 200 && -s "$file" ]]; then
            digest=$(sha256sum "$file")
            digest=${digest%% *}
            if [[ -z "$expected" || "$digest" == "$expected" ]]; then valid=yes; fi
        fi
        printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n' \
            "${labels[$index]}" "$round" "$code" "$bytes" "$seconds" "$speed" "$valid" "$digest"
        printf '%s\t%s\t%s\t%s\n' "${labels[$index]}" "$bytes" "$seconds" "$valid" >> "$probe_dir/results"
    done
done
# Require two complete valid downloads. Rank by aggregate throughput, including
# connection latency; the reverse second round reduces order/cache bias.
winner=$(awk -F '\t' '$4=="yes" {n[$1]++; bytes[$1]+=$2; seconds[$1]+=$3}
    END {best=-1; for (s in n) if (n[s]==2 && seconds[s]>0) {
        rate=bytes[s]/seconds[s]; if(rate>best) {best=rate; winner=s}
    } print winner}' "$probe_dir/results")
if [[ -z "$winner" ]]; then
    echo 'No source completed both probes; keep current configuration and diagnose.' >&2
    exit 1
fi
printf 'SELECTED=%s\n' "$winner"
