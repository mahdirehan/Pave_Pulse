# LinkedIn case-study post — Paveagent IRI

LinkedIn-ready copy (methodology, results, comparisons, and design). Paste either version below as needed.

---

## Main post

**How we validated a smartphone road-survey app against laser IRI — and what the field taught us**

Road roughness (IRI) is usually measured with specialist laser systems and dedicated survey vehicles. That works — but it’s costly, slow to mobilise, and hard to run at network scale.

We built **Paveagent**: a mobile road-survey application that estimates roughness (eIRI) while driving, and captures location, interval photos, and video in one survey workflow.

What follows is the **design and validation journey** — not the internals.

---

**1. Design intent**

We set out to answer a practical question:

*Can field teams collect usable roughness data with a phone, in a format comparable to established reference methods?*

Design priorities were:

- Survey while driving (live feedback for the operator)
- Distance-based reporting aligned with how road agencies think about chainage
- Side-by-side comparison with **LCMS** (laser ground truth) and, where available, **Roadroid**
- Tunable field settings so the same app can adapt to vehicle, mounting, and road type
- A complete survey package: track + images + video, not a single number on a screen

---

**2. Methodology**

**Reference:** LCMS laser profilometry as ground truth
**Secondary reference:** Roadroid (another smartphone-based approach)
**Routes:** E77 and D86 (ECIL field campaigns, summer 2026)
**Approach:** Drive the corridor → export survey results → align by distance → compare section averages and roughness bands

We treated calibration as a **closed loop**:

**survey → compare → adjust field settings / product defaults → resurvey → reassess**

Not a one-time lab calibration.

---

**3. Campaign 1 — 13 June 2026 (V01)**

First structured comparison on **E77** and **D86**.

**E77 (headline results vs LCMS):**

| Section | Approx. segments | App vs LCMS |
|---------|------------------|-------------|
| Main E77 test | ~1,000+ | **~94%** of LCMS |
| Inc direction | ~300 | **~109%** |
| DcW direction | ~300 | **~156%** |

On the main E77 test, by roughness band:

- **Smooth** roads: ~**102%** of LCMS
- **Fair** roads: ~**61%**
- **Rough** roads: ~**39%**

**D86** showed a different pattern on the same campaign:

- Severe distress sections: app **under** LCMS (~**62%**)
- Moderate sections: app **over** LCMS (~**116–121%**)

**What that meant for design:**
Overall averages can look acceptable while distress classes still disagree. Peak *locations* often lined up; *amplitude* still needed work — especially on rough pavement. Roadroid on E77 tended to sit **below** LCMS in this campaign.

---

**4. Product response — mid-cycle redesign**

After June, we redesigned how surveys report roughness:

- Move from time-based sampling to **distance-based intervals** (so results sit on the same chainage grid as LCMS)
- Strengthen orientation-independent sensing behaviour in the field product
- Add operator-facing **calibration controls** (sensitivity, noise behaviour, scaling)
- Publish clearer targets for LCMS agreement across smooth and rough conditions

Aim: fewer false readings on smooth roads, better absolute alignment with laser reference, and cleaner comparison workbooks.

---

**5. Campaign 2 — 4 July 2026 (V02)**

Separate E77 campaign after the mid-cycle product update.

| Section | Approx. segments | App vs LCMS | Roadroid vs LCMS |
|---------|------------------|-------------|------------------|
| E77.1_2 | ~600 | **~43%** | ~**1.8×** high |
| E77.3 | ~650 | **~45%** | ~**2.0×** high |
| E77.5 | ~500 | **~39%** | ~**1.5×** high |

**Interpretation (methodology, not mechanics):**
The update reduced over-sensitivity — but July results came in systematically **low** vs LCMS (~40% range across sections). Roadroid swung the other way, often **well above** LCMS.

June vs July on E77:

| | June (V01) | July (V02) |
|--|------------|------------|
| App vs LCMS | ~94–157% | ~39–45% |
| Roadroid vs LCMS | Often under | Often 1.5–2× over |
| Typical survey speed | Higher (~75–105 km/h) | Lower (~40–50 km/h) |

Lesson: calibration is a product decision. Over-correcting smooth-road bias can under-report the whole corridor.

---

**6. Recalibration — back toward field reality**

July data pushed a deliberate reset:

- Keep the **better survey design** (distance-based reporting, clearer chainage)
- Restore **field sensitivity** closer to the June-era behaviour that tracked LCMS better overall
- Fine-tune in the field so **spikes rise** without lifting the **smooth baseline** as much as a blunt global increase would

Next step in the methodology: re-drive the same corridors and publish the next comparison workbook before calling the loop closed.

---

**7. What we learned (design takeaways)**

1. **Validate by road class, not route average alone** — smooth, moderate, and severe can fail in opposite directions.
2. **Two phone apps can disagree with each other and with LCMS** — multi-reference comparison is essential.
3. **Operator workflow matters** — settings, vehicle, speed, and mounting are part of the method, not footnotes.
4. **Honesty builds trust** — phone-based eIRI is for scalable screening and monitoring; laser remains the gold standard for absolute surface profile.
5. **Product lifecycle = field lifecycle** — ship, survey, compare, adjust, resurvey.

---

**Where we are**

Paveagent today is a field survey tool for roughness estimation plus media capture, with calibration controls designed for operators — and a validation trail against LCMS and Roadroid on live corridors.

We’re still iterating. That’s the point.

If you work in pavement management, asset inspection, or field sensing, I’d welcome a conversation on **validation methods** and network screening workflows — not just demos.

#RoadAssetManagement #IRI #PavementEngineering #Infrastructure #FieldValidation #CivilEngineering #SmartRoads #AssetManagement

---

## Shorter alternate

Most IRI still comes from laser survey trucks.

We built **Paveagent** — a phone-based road survey app for estimated roughness (eIRI), with GPS, photos, and video in one workflow.

Then we validated it the hard way: **against LCMS**, with **Roadroid** as a second reference, on **E77 and D86**.

**June:** on the main E77 run, the app was ~**94% of LCMS** overall and ~**102%** on smooth sections. Distressed D86 told a harder story — moderate over-read, severe under-read.

**Mid-cycle:** we redesigned reporting around **distance/chainage**, added operator calibration, and tightened alignment goals with laser reference.

**July:** after that update, E77 came in at ~**40% of LCMS**. Roadroid often ran **1.5–2× high**. Over-correction taught us as much as under-correction.

**Now:** keep the stronger survey design; restore field sensitivity; re-drive and republish comparisons before we call it done.

Smartphone IRI isn’t a launch day claim. It’s a **methodology loop**: survey → compare → recalibrate → resurvey.

Happy to compare notes with anyone doing network-scale pavement monitoring.

#IRI #Pavement #Infrastructure #FieldValidation #CivilEngineering
