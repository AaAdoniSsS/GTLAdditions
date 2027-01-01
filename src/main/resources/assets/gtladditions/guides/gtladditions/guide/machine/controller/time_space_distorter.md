---
navigation:
  title: Time Space Distorter
  icon: time_space-distorter
  parent: controller/multiblock_controller.md
  position: 10
item_ids:
  - time_space-distorter
---

# Time Space Distorter

<BlockImage id="gtladditions:time_space-distorter" scale="8" />

* Energy consumption ratio: 0.1.
* Has [Multi Recipe Types](../multi_type.md): Quantum Manipulator and Deep Chemical Distortion.
* When running a **Deep Chemical Distortion recipe**, the parallel count is: machine parallel / recipe required temperature^0.8.
* QFT/DISTORT recipes entering this machine have their chance inputs reduced to one tenth, their corresponding tier chance boosts set to 0, and chance-consumed NanoSwarms become non-consumable.
* Each Time Space Distorter owns an **independent cosmic string spectrum**: targets, survey progress, cycle timing and boosted uses belong to that host only and do not affect other hosts. The old "Amplification Time 1/2/3" and Equally Divided Mode no longer apply.

## Cosmic String Spectrum and Survey

* The spectrum has three chords: Infinity, Hypogen and Spacetime, corresponding to <Color color="#55FFFF"><FluidLink id="gtceu:infinity" /></Color>, <Color color="#55FFFF"><FluidLink id="gtceu:hypogen" /></Color> and <Color color="#55FFFF"><FluidLink id="gtceu:spacetime" /></Color>.
* Each chord is sampled in four stages: Fundamental, 2nd Harmonic, 3rd Harmonic and Phase Correction; each completed stage adds 25% progress. Each stage requests one of four distinct sample doses from 100, 200, 400, 600 and 800 mB. Supply exactly that dose of the corresponding fluid to an LV Huge Input Hatch; each stage is supplied only once. The total sampling consumption does not affect the production dose.
* The chord's **production dose** = Fundamental + 2nd Harmonic + 3rd Harmonic + Phase Correction (Phase Correction may be negative). It ranges from 10 to 1000 mB in 10 mB steps.
* In the machine's **Cosmic String Spectrum** tab:
  * Infinity/Hypogen/Spacetime: select the chord to survey;
  * **Start/Stop Excitation**: start or stop surveying the selected chord;
  * **Merge for Production**: merge every completed chord (100% progress) and enter production;
  * **Exit Production**: return to surveying, clearing the merged mark while keeping chord survey progress and boosted uses.
* Production recipes do not run while surveying; they run after merging. Exit production before surveying remaining unfinished chords.
* The [Vientiane Transcription Nodes](../part/vientiane_transcription_node.md) in the structure provide the pulse switch and the three meters. With full wiring (pulse switch + three meters), a continuously strobing external clock can advance the survey automatically, and each meter stops requesting fluid once its target is reached.

## Meter Nodes and Redstone Signals

* The Infinity Meter, Hypogen Meter and Spacetime Meter nodes request fluid for their chord via the **redstone signal strength emitted on the front**. The strength is a fixed code, not proportional to the amount; a meter node only emits the strengths in the table below:

| Signal strength | Amount | When it is emitted |
| --- | --- | --- |
| 0 | Stop supply | No request (not this chord's turn, not merged, not solved, or target already reached) |
| 1 | 10 mB | Production top-up in 10 mB steps |
| 4 | 200 mB | Survey sample stage for 200 mB |
| 7 | 400 mB | Survey sample stage for 400 mB |
| 10 | 600 mB | Survey sample stage for 600 mB |
| 13 | 800 mB | Survey sample stage for 800 mB |
| 14 | Recover old fluid | Fully wired and the cycle is due (Rerolling) |
| 15 | 100 mB | Survey sample stage for 100 mB, or production top-up in 100 mB steps |

* Surveying: when it is this chord's turn and the current stage needs its sample fluid, 100/200/400/600/800 mB output signal strengths 15/4/7/10/13 respectively; the meter outputs 0 when the chord is not selected, it is not this chord's turn, or the current stage is already satisfied.
* Production: only 1 (10 mB) and 15 (100 mB) are emitted, as selected by the node GUI's **Metering dose** mode. **Auto 100 + 10 mB** requests 100 mB until less than 100 mB remains, then 10 mB; **10 mB only** always requests 10 mB; **100 mB only** requests 100 mB only while at least 100 mB remains and stops below that.
* The Pulse Switch only reads a rising edge on its front and does not use signal strength. See [Vientiane Transcription Node](../part/vientiane_transcription_node.md) for node roles and dose modes.

## Chord Supply and Boosted Uses

* After merging, only merged chords take part in the boost and require fluid; every merged chord must exactly reach its production dose. Chord fluids can only be supplied through LV Huge Input Hatches (each has 1 input slot); chord fluid in any other hatch is not recognized, metered, drained or consumed. Only one LV Huge Input Hatch may hold a given chord fluid; empty that hatch before retrying a misfilled slot.
* Each consumed portion (one exact production dose of every merged chord) adds **20 boosted uses**, with a hard cap of **1000**. This rule is fixed and no longer reads the `normalRecipeUses` config.
* While the machine is formed, working enabled, in production and not in the reroll window, every merged chord being exactly ready makes the host consume one portion per tick and gain 20 boosted uses, up to 1000. Each boosted recipe start consumes 1 use; one parallel batch counts once.
* With no stored uses, if every merged chord is still exactly ready, starting a recipe consumes one portion on the spot for that start and leaves 19 uses (the current start + 19 future starts = 20 uses per portion).
* Boosted uses belong to the merged chord combination: after a spectrum reroll, merging the same combination again inherits the uses; merging a different combination (for example one chord -> two/three chords, or three chords -> one/two chords) clears the uses at merge, so old uses cannot pay for the new combination's multiplier. Exiting production and merging the same combination again, saving/reloading and breaking/replacing preserve the uses.
* The host's main page always shows `Boosted uses x/1000 left` (surveying, unmerged, production and rerolling); the three chord lines show each chord's name and surveyed value, with Unsurveyed or Not merged when applicable. Otherwise they show only the value when boosted uses are available, and append Ready or Not ready when they are not.
* During the reroll window (fully wired and cycle due), no new recipe is started and auto-charging stops; a recipe that started before the cycle became due finishes normally with its existing boost.

## Boost Effects

Only merged chords take effect, and their bonuses stack:

* **Infinity chord**: all outputs with a chance above 0 become guaranteed; output quantity is unchanged.
* **Hypogen chord**: output quantity x1.5.
* **Spacetime chord**: output quantity x1.5.
* With both Hypogen and Spacetime, output quantity is x3.0; output multipliers apply only to recipe outputs and do not change recipe duration.
* When all three chords are merged and a boost is active, 16 threads and lossless overclocking (Extreme Mode) are additionally enabled.
* Due to the intrinsic unpredictability of miracles, the Miracle Crystal recipe's probabilities cannot be modified.

<Recipe id="gtceu:qft/make_miracle_crystal" />

## Periodic Reroll

* The cycle is fixed at **2 minutes** and always enabled; it cannot be disabled or changed. The `/chronoscycle` command has been removed.
* Each host times independently: once all three chords of that host are surveyed (merging is not required) and the machine is fully wired, the 2-minute timer starts, and the cycle becomes due 2 minutes later.
* When due, the host enters **Rerolling**:
  * Meter nodes output 14 and stop normal supply;
  * The host automatically empties Infinity, Hypogen and Spacetime from its LV Huge Input Hatches, so external recovery is no longer required;
  * No new production recipe is started after the cycle becomes due; a recipe already running finishes normally (the running recipe is not interrupted, like the soft hammer's "pause after this recipe" option), and then the machine pauses; if the machine is already idle when the cycle becomes due, it pauses immediately;
  * After the three chord fluids have been empty for 12 consecutive game ticks, a new rising edge on the front of the Pulse Switch rerolls the spectrum, resumes the machine and enters surveying.
* If the machine remains in Rerolling, check the Pulse Switch facing and whether a real external clock produces a 0 -> 1 rising edge on its front, whether LV Huge Input Hatches are being continuously refilled, and whether the recipe running when the cycle became due is still running or waiting for input/power.
* A reroll resets this host's targets and sampling progress; boosted uses are inherited only if the combination merged again is the same as before.
* The old save-wide shared spectrum has been removed. On first load, an old host generates its own new spectrum and returns to surveying; boosted uses and their combination ownership stored in the machine are kept.
