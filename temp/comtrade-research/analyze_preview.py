from __future__ import annotations

import csv
import hashlib
import json
from collections import Counter, OrderedDict, defaultdict
from decimal import Decimal, ROUND_HALF_UP
from pathlib import Path

BASE = Path(r"D:\Global Trade Intelligence\temp\comtrade-research")
RAW = BASE / "india_germany_2022_exports_HS_preview.json"
DERIVED = BASE / "india_germany_2022_exports_HS_preview_derived.csv"

raw_bytes = RAW.read_bytes()
text = raw_bytes.decode("utf-8")
payload = json.loads(text, parse_float=Decimal, parse_int=int)
rows = payload["data"]
print(f"raw_bytes={len(raw_bytes)} raw_sha256={hashlib.sha256(raw_bytes).hexdigest().upper()}")
print(f"payload_keys={list(payload.keys())} count={payload['count']} data_len={len(rows)} elapsed={payload['elapsedTime']} error={payload['error']!r}")

# Preserve first-seen source field order.
field_order = []
for row in rows:
    for key in row:
        if key not in field_order:
            field_order.append(key)
print(f"field_count={len(field_order)}")
print("fields=" + ",".join(field_order))


def canonical_cell(value):
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    if isinstance(value, Decimal):
        return format(value, "f")
    return str(value)


# Derived flat CSV: all source fields, no added columns, rows in source order.
with DERIVED.open("w", newline="", encoding="utf-8") as fh:
    writer = csv.writer(fh, lineterminator="\n")
    writer.writerow(field_order)
    for row in rows:
        writer.writerow([canonical_cell(row.get(field)) for field in field_order])
print(f"derived_bytes={DERIVED.stat().st_size} derived_sha256={hashlib.sha256(DERIVED.read_bytes()).hexdigest().upper()} derived_rows={len(rows)}")

# Field union / type / null summary.
summary = OrderedDict()
for field in field_order:
    types = Counter()
    nulls = 0
    nonnull = 0
    samples = []
    for row in rows:
        value = row.get(field)
        if value is None:
            nulls += 1
        else:
            nonnull += 1
            types[type(value).__name__] += 1
            if len(samples) < 3 and str(value) not in samples:
                samples.append(str(value))
    summary[field] = (nonnull, nulls, dict(types), samples)
print("\n=== FIELD SUMMARY ===")
for field, (nonnull, nulls, types, samples) in summary.items():
    print(f"{field}: nonnull={nonnull} null={nulls} types={types} samples={samples}")

print("\n=== CONSTANTS / CARDINALITY ===")
for field in field_order:
    values = Counter(row.get(field) for row in rows)
    if len(values) <= 12:
        rendered = ", ".join(f"{k!r}:{v}" for k, v in values.most_common())
        print(f"{field}: distinct={len(values)} -> {rendered}")
    else:
        print(f"{field}: distinct={len(values)}")

# Granularity and key behavior.
print("\n=== COMMODITY GRANULARITY ===")
gran = Counter((len(row["cmdCode"]), row["isAggregate"], row["isReported"]) for row in rows)
for key, count in sorted(gran.items()):
    print(f"cmd_len={key[0]} isAggregate={key[1]} isReported={key[2]} count={count}")
codes = [row["cmdCode"] for row in rows]
print(f"cmdCode_distinct={len(set(codes))} sorted_non_decreasing={codes == sorted(codes)} first={codes[0]} last={codes[-1]}")
for length in (2, 4, 6):
    subset = [code for code in codes if len(code) == length]
    print(f"len_{length}: count={len(subset)} first={subset[0]} last={subset[-1]}")
full_tuples = [tuple(canonical_cell(row.get(field)) for field in field_order) for row in rows]
print(f"full_row_duplicates={len(full_tuples) - len(set(full_tuples))}")

# Leaf rows and chapters.
leaf_rows = [row for row in rows if len(row["cmdCode"]) == 6]
aggregate_rows = [row for row in rows if len(row["cmdCode"]) in (2, 4)]
print(f"leaf_rows={len(leaf_rows)} aggregate_rows={len(aggregate_rows)}")
leaf_by_chapter = defaultdict(list)
for row in leaf_rows:
    leaf_by_chapter[row["cmdCode"][:2]].append(row)
print("leaf_chapters=" + ", ".join(f"{ch}:{len(v)}" for ch, v in sorted(leaf_by_chapter.items())))

# Primary value / valuation relationships.
print("\n=== VALUE FIELDS ===")
for candidate in ("fobvalue", "cifvalue", "primaryValue"):
    equal = sum(1 for row in rows if row["primaryValue"] == row[candidate])
    print(f"primaryValue == {candidate}: {equal}/{len(rows)}")
print("fobvalue == primaryValue for non-null fob rows:", sum(1 for row in rows if row["fobvalue"] is not None and row["fobvalue"] == row["primaryValue"]))
print("primaryValue != fobvalue rows:", [row["cmdCode"] for row in rows if row["primaryValue"] != row["fobvalue"]])


def frac_digits(value: Decimal) -> int:
    exponent = value.as_tuple().exponent
    return max(0, -exponent) if isinstance(exponent, int) else 0


for measure in ("primaryValue", "fobvalue", "qty", "altQty", "netWgt", "grossWgt"):
    present = [row[measure] for row in rows if row[measure] is not None]
    scale = Counter(frac_digits(v) for v in present)
    nonzero = sum(1 for v in present if v != 0)
    negative = sum(1 for v in present if v < 0)
    print(f"{measure}: present={len(present)} null={len(rows)-len(present)} zero={len(present)-nonzero} nonzero={nonzero} negative={negative} scale={dict(sorted(scale.items()))} min={min(present)} max={max(present)}")

leaf_value_sum = sum((row["primaryValue"] for row in leaf_rows), Decimal(0))
all_value_sum = sum((row["primaryValue"] for row in rows), Decimal(0))
print(f"leaf_primaryValue_sum={leaf_value_sum} leaf_sum_2dp_half_up={leaf_value_sum.quantize(Decimal('0.01'), rounding=ROUND_HALF_UP)}")
print(f"all_rows_primaryValue_sum={all_value_sum}")
print(f"leaf_rows_primaryValue_gt_2dp={sum(1 for row in leaf_rows if frac_digits(row['primaryValue']) > 2)}")
print(f"leaf_rows_primaryValue_3dp={sum(1 for row in leaf_rows if frac_digits(row['primaryValue']) == 3)}")
print(f"leaf_sum_if_each_2dp_then_summed={sum((row['primaryValue'].quantize(Decimal('0.01'), rounding=ROUND_HALF_UP) for row in leaf_rows), Decimal(0))}")

# Published aggregate rows vs leaf sums, by chapter and 4-digit heading.
print("\n=== PUBLISHED AGGREGATES VS LEAF SUMS ===")
chapter_aggs = {row["cmdCode"]: row for row in rows if len(row["cmdCode"]) == 2}
heading_aggs = {row["cmdCode"]: row for row in rows if len(row["cmdCode"]) == 4}
leaf_sum_by_heading = defaultdict(Decimal)
leaf_count_by_heading = Counter()
leaf_unit_sets_by_heading = defaultdict(set)
for row in leaf_rows:
    heading = row["cmdCode"][:4]
    leaf_sum_by_heading[heading] += row["primaryValue"]
    leaf_count_by_heading[heading] += 1
    leaf_unit_sets_by_heading[heading].add(row["qtyUnitCode"])
leaf_sum_by_chapter = defaultdict(Decimal)
leaf_count_by_chapter = Counter()
leaf_unit_sets_by_chapter = defaultdict(set)
for row in leaf_rows:
    chapter = row["cmdCode"][:2]
    leaf_sum_by_chapter[chapter] += row["primaryValue"]
    leaf_count_by_chapter[chapter] += 1
    leaf_unit_sets_by_chapter[chapter].add(row["qtyUnitCode"])

for chapter in sorted(leaf_by_chapter):
    agg = chapter_aggs.get(chapter)
    leaf_sum = leaf_sum_by_chapter[chapter]
    print(f"chapter {chapter}: leaf_rows={leaf_count_by_chapter[chapter]} leaf_sum={leaf_sum} leaf_units={sorted(leaf_unit_sets_by_chapter[chapter])} | agg_present={agg is not None} agg_primary={agg['primaryValue'] if agg else None} agg_qtyUnit={agg['qtyUnitCode'] if agg else None} agg_qty={agg['qty'] if agg else None} diff={agg['primaryValue'] - leaf_sum if agg else None}")

heading_mismatch = []
heading_match = 0
for heading, agg in sorted(heading_aggs.items()):
    if heading[:2] not in leaf_by_chapter:
        continue
    diff = agg["primaryValue"] - leaf_sum_by_heading[heading]
    if diff == 0:
        heading_match += 1
    else:
        heading_mismatch.append((heading, agg["primaryValue"], leaf_sum_by_heading[heading], diff, heading[:2] == codes[-1][:2]))
print(f"heading_aggregates_compared={heading_match + len(heading_mismatch)} exact_match={heading_match} mismatch={len(heading_mismatch)}")
for item in heading_mismatch[:20]:
    print("heading_mismatch", item)

# Units / quantities.
print("\n=== UNITS AND QUANTITIES ===")


def granularity(row):
    return "leaf6" if len(row["cmdCode"]) == 6 else ("agg4" if len(row["cmdCode"]) == 4 else "agg2")


for qfield in ("qtyUnitCode", "altQtyUnitCode"):
    print(f"-- {qfield} by granularity --")
    counter = Counter((granularity(row), row[qfield]) for row in rows)
    for key, count in sorted(counter.items()):
        print(f"{key[0]} unit={key[1]}: {count}")

print("qtyUnitAbbr nonnull:", sum(1 for row in rows if row["qtyUnitAbbr"] is not None))
print("qty==altQty:", sum(1 for row in rows if row["qty"] == row["altQty"]))
print("qtyUnitCode==altQtyUnitCode:", sum(1 for row in rows if row["qtyUnitCode"] == row["altQtyUnitCode"]))
diff_alt = [row for row in rows if row["qty"] != row["altQty"] or row["qtyUnitCode"] != row["altQtyUnitCode"]]
print(f"rows_with_alt_difference={len(diff_alt)}")
print("alt difference by granularity:", Counter(granularity(row) for row in diff_alt))
print("alt difference sample (leaf first):")
for row in sorted(diff_alt, key=lambda r: (len(r["cmdCode"]), r["cmdCode"]))[:12]:
    print(f"  {row['cmdCode']} qty={row['qty']} unit={row['qtyUnitCode']} altQty={row['altQty']} altUnit={row['altQtyUnitCode']} netWgt={row['netWgt']} isQtyEst={row['isQtyEstimated']} isAltEst={row['isAltQtyEstimated']} legacy={row['legacyEstimationFlag']}")

print("leaf qtyUnitCode counts:", dict(sorted(Counter(row["qtyUnitCode"] for row in leaf_rows).items())))
print("leaf chapters with >1 qtyUnitCode:", [ch for ch, units in sorted(leaf_unit_sets_by_chapter.items()) if len(units) > 1])
print("leaf headings with >1 qtyUnitCode:", [h for h, units in sorted(leaf_unit_sets_by_heading.items()) if len(units) > 1])
print("rows qty==0:", sum(1 for row in rows if row["qty"] == 0), "by granularity:", dict(Counter(granularity(row) for row in rows if row["qty"] == 0)))
print("rows unit==-1 and qty!=0:", [(row["cmdCode"], row["qty"]) for row in rows if row["qtyUnitCode"] == -1 and row["qty"] != 0])

# For headings with all leaf rows in one unit, does agg4 qty equal sum of leaf qty? For mixed-unit headings, what does UN emit?
print("\n=== QTY AGGREGATE BEHAVIOR BY HEADING ===")
agg4_behavior = Counter()
examples = {}
for heading, agg in sorted(heading_aggs.items()):
    units = leaf_unit_sets_by_heading[heading]
    child_leaf_rows = [row for row in leaf_rows if row["cmdCode"].startswith(heading)]
    child_qty_sum = sum((row["qty"] for row in child_leaf_rows), Decimal(0))
    if len(units) == 1:
        same_unit = agg["qtyUnitCode"] in units
        qty_match = abs(agg["qty"] - child_qty_sum) <= Decimal("0.001")
        bucket = f"single_unit agg_same_unit={same_unit} qty_equals_leaf_sum={qty_match}"
    else:
        bucket = f"mixed_units agg_unit={agg['qtyUnitCode']} agg_qty_zero={agg['qty'] == 0}"
    agg4_behavior[bucket] += 1
    examples.setdefault(bucket, (heading, sorted(units), str(agg["qty"]), str(agg["qtyUnitCode"]), str(child_qty_sum)))
for bucket, count in sorted(agg4_behavior.items()):
    print(f"{bucket}: {count}; example={examples[bucket]}")

# Net/gross weight.
print("\n=== WEIGHT ===")
for measure in ("netWgt", "grossWgt"):
    dist = Counter()
    for row in rows:
        value = row[measure]
        if value is None:
            bucket = "null"
        elif value == 0:
            bucket = "zero"
        else:
            bucket = "positive"
        dist[(granularity(row), bucket)] += 1
    print(measure, dict(sorted(dist.items())))
print("grossWgt distinct:", sorted(set(row["grossWgt"] for row in rows)))
null_net = [row for row in rows if row["netWgt"] is None]
for row in null_net:
    print("null_netWgt row:", {k: (str(row[k]) if isinstance(row[k], Decimal) else row[k]) for k in ("cmdCode", "isAggregate", "isReported", "primaryValue", "qty", "qtyUnitCode", "netWgt", "grossWgt", "isNetWgtEstimated", "legacyEstimationFlag")})
print("leaf netWgt==0 count:", sum(1 for row in leaf_rows if row["netWgt"] == 0), "leaf netWgt null count:", sum(1 for row in leaf_rows if row["netWgt"] is None), "leaf netWgt positive:", sum(1 for row in leaf_rows if row["netWgt"] is not None and row["netWgt"] > 0))
print("leaf netWgt == leaf qty count:", sum(1 for row in leaf_rows if row["netWgt"] is not None and row["netWgt"] == row["qty"]), "of", len(leaf_rows))
print("leaf netWgt != qty sample:")
shown = 0
for row in leaf_rows:
    if row["netWgt"] != row["qty"]:
        print(f"  {row['cmdCode']} unit={row['qtyUnitCode']} qty={row['qty']} netWgt={row['netWgt']} grossWgt={row['grossWgt']} isQtyEst={row['isQtyEstimated']} isNetEst={row['isNetWgtEstimated']} legacy={row['legacyEstimationFlag']}")
        shown += 1
        if shown >= 12:
            break
print("leaf netWgt != qty count:", sum(1 for row in leaf_rows if row["netWgt"] != row["qty"]))

# Flags cross-tab.
print("\n=== FLAGS CROSS-TAB ===")
flag_counter = Counter()
for row in rows:
    key = (
        granularity(row),
        row["legacyEstimationFlag"],
        row["isQtyEstimated"],
        row["isAltQtyEstimated"],
        row["isNetWgtEstimated"],
        row["isGrossWgtEstimated"],
        row["isReported"],
        row["isAggregate"],
    )
    flag_counter[key] += 1
for key, count in sorted(flag_counter.items()):
    print(f"gran={key[0]} legacy={key[1]} qtyEst={key[2]} altEst={key[3]} netEst={key[4]} grossEst={key[5]} isReported={key[6]} isAggregate={key[7]} => {count}")
print("legacyEstimationFlag by granularity:")
for key, count in sorted(Counter((granularity(row), row["legacyEstimationFlag"]) for row in rows).items()):
    print(f"  {key}: {count}")

# Sample leaf rows of each unit, and mixed-unit headings.
print("\n=== UNIT EXAMPLES (leaf rows) ===")
for unit in sorted(set(row["qtyUnitCode"] for row in leaf_rows)):
    matches = [row for row in leaf_rows if row["qtyUnitCode"] == unit][:5]
    for row in matches:
        print(f"unit={unit} cmd={row['cmdCode']} primary={row['primaryValue']} qty={row['qty']} netWgt={row['netWgt']} grossWgt={row['grossWgt']} qtyEst={row['isQtyEstimated']} netEst={row['isNetWgtEstimated']} legacy={row['legacyEstimationFlag']}")

# Rows with non-standard values for inspection.
print("\n=== NOTABLE LEAF ROWS ===")
print("leaf rows with legacy!=0 sample:")
shown = 0
for row in leaf_rows:
    if row["legacyEstimationFlag"] != 0:
        print(f"  {row['cmdCode']} primary={row['primaryValue']} qty={row['qty']} unit={row['qtyUnitCode']} netWgt={row['netWgt']} grossWgt={row['grossWgt']} qtyEst={row['isQtyEstimated']} netEst={row['isNetWgtEstimated']} legacy={row['legacyEstimationFlag']}")
        shown += 1
        if shown >= 8:
            break

print("\n=== FIRST AND LAST 3 RAW-ORDER ROWS ===")
for row in rows[:3] + rows[-3:]:
    print({k: (str(v) if isinstance(v, Decimal) else v) for k, v in row.items() if k in ("cmdCode", "isAggregate", "isReported", "primaryValue", "fobvalue", "cifvalue", "qty", "qtyUnitCode", "netWgt", "grossWgt", "legacyEstimationFlag")})
