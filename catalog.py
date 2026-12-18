"""Build the offline index from a private Fretbook tempo evidence CSV."""
from pathlib import Path
import csv, json, sys
rows = []
with open(sys.argv[1], encoding='utf-8-sig', newline='') as source:
    for row in csv.DictReader(source):
        if not row['BPM']:
            continue
        bpm = int(row['BPM'])
        assert 30 <= bpm <= 260
        rows.append([row['Artist'], row['Title'], bpm, row['Evidence']])
assert len(set(tuple(row[:2]) for row in rows)) == len(rows)
assets = Path(__file__).parent / 'src/main/assets'
assets.mkdir(exist_ok=True, parents=True)
(assets / 'beats.json').write_text(json.dumps(rows, ensure_ascii=False), encoding='utf-8')
print(len(rows), 'tempos')
