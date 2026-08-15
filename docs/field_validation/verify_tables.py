"""Verify Section 11 embedded tables against V01/V02 workbooks."""
import pandas as pd
from pathlib import Path

BASE = Path(__file__).resolve().parent
V01 = BASE / "Comparison File Roadroid, New Application and LCMS Results_V01.xlsx"
V02 = BASE / "Comparison File Roadroid, New Application and LCMS Results_V02 - Copy.xlsx"

COLS = [
    "lcms_chain",
    "lcms_speed",
    "lcms_iri",
    "rr_dist",
    "rr_speed",
    "rr_iri",
    "app_dist",
    "app_speed",
    "app_iri",
]


def detail_stats(path: Path, sheet: str) -> dict:
    df = pd.read_excel(path, sheet_name=sheet, header=2)
    df.columns = COLS[: df.shape[1]]
    for c in COLS:
        if c in df.columns:
            df[c] = pd.to_numeric(df[c], errors="coerce")
    sub = df.dropna(subset=["lcms_iri", "rr_iri", "app_iri"], how="any")
    n = len(sub)
    lcms = sub["lcms_iri"].mean()
    rr = sub["rr_iri"].mean()
    app = sub["app_iri"].mean()
    spd = sub["app_speed"].mean()
    return {
        "n": n,
        "lcms": round(lcms, 3),
        "rr": round(rr, 3),
        "app": round(app, 3),
        "ratio": round(100 * app / lcms),
        "spd": round(spd, 1),
    }


def summary_stats(path: Path, test_index: int) -> dict:
    df = pd.read_excel(path, sheet_name="Summary_E77", header=None)
    tests = []
    current = None
    block = {}
    for _, r in df.iterrows():
        if pd.notna(r[0]) and str(r[0]).startswith("Test"):
            if block:
                tests.append(block)
            current = str(r[0])
            block = {"test": current}
        desc = str(r[1]) if pd.notna(r[1]) else ""
        if "Average Value of IRI (LCMS)" in desc:
            block["lcms"] = float(r[2])
            block["n_lcms"] = None
        elif "Average Value of IRI (Roadroid)" in desc:
            block["rr"] = float(r[2])
        elif "Average Value of IRI (New Application)" in desc:
            block["app"] = float(r[2])
            block["ratio"] = round(100 * block["app"] / block["lcms"])
    if block:
        tests.append(block)
    return tests[test_index - 1]


DOC = {
    "E77_IRI_TEST_13-06-2026": (1035, 1.089, 0.964, 1.024, 94, 76.8),
    "E77_IRI_Inc_TEST_03_13-06-2026_": (306, 2.188, 1.134, 2.381, 109, 105.3),
    "E77_IRI_DcW_TEST_03_13-06-2026_": (325, 1.106, 0.975, 1.730, 156, 92.9),
    "D86_IRI_INC_TEST_01_13-06-2026_": (None, 3.034, None, 1.868, 62, None),
    "D86_IRI_DCW_TEST_01_13-06-2026_": (None, 1.235, None, 1.497, 121, None),
    "D86_IRI_DcW_TEST_03_L3": (None, 1.673, None, 1.946, 116, None),
    "E77.1_2": (622, 1.311, 2.342, 0.563, 43, 43.8),
    "E77.3": (652, 1.265, 2.564, 0.568, 45, 49.5),
    "E77.5": (521, 1.418, 2.162, 0.555, 39, 41.7),
}

V01_SHEETS = [
    "E77_IRI_TEST_13-06-2026",
    "E77_IRI_Inc_TEST_03_13-06-2026_",
    "E77_IRI_DcW_TEST_03_13-06-2026_",
    "D86_IRI_INC_TEST_01_13-06-2026_",
    "D86_IRI_DCW_TEST_01_13-06-2026_",
    "D86_IRI_DcW_TEST_03_L3",
]

all_ok = True
for sheet in V01_SHEETS:
    s = detail_stats(V01, sheet)
    d = DOC[sheet]
    ok = []
    if d[0]:
        ok.append(abs(s["n"] - d[0]) <= 10)
    ok.append(abs(s["lcms"] - d[1]) < 0.02)
    if d[2]:
        ok.append(abs(s["rr"] - d[2]) < 0.02)
    ok.append(abs(s["app"] - d[3]) < 0.02)
    ok.append(abs(s["ratio"] - d[4]) <= 2)
    if d[5]:
        ok.append(abs(s["spd"] - d[5]) < 0.5)
    match = all(ok)
    all_ok &= match
    print(f"V01 {sheet}: detail={s} MATCH={match}")

for idx, sheet in enumerate(["E77.1_2", "E77.3", "E77.5"], start=1):
    summ = summary_stats(V02, idx)
    detail = detail_stats(V02, sheet)
    d = DOC[sheet]
    ok = [
        abs(summ["lcms"] - d[1]) < 0.01,
        abs(summ["rr"] - d[2]) < 0.01,
        abs(summ["app"] - d[3]) < 0.01,
        abs(summ["ratio"] - d[4]) <= 1,
    ]
    match = all(ok)
    all_ok &= match
    print(
        f"V02 {sheet}: summary_lcms={summ['lcms']} rr={summ['rr']} app={summ['app']} "
        f"ratio={summ['ratio']}% detail_n={detail['n']} spd={detail['spd']} MATCH={match}"
    )

print("ALL_MATCH=" + str(all_ok))
