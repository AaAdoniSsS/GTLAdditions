---
navigation:
  title: Vientiane Transcription Node
  icon: vientiane_transcription_node
  parent: part/machine_part_index.md
  position: 10
item_ids:
  - gtladditions:vientiane_transcription_node
---

# Vientiane Transcription Node

<BlockImage id="gtladditions:vientiane_transcription_node" scale="4" />

* Can be installed on the <Color color="#55FFFF"><ItemLink id="gtladditions:catalytic_cascade_array" /></Color>, <Color color="#55FFFF"><ItemLink id="gtladditions:reverse_time_boosting_engine" /></Color> modules and the <Color color="#55FFFF"><ItemLink id="gtladditions:time_space-distorter" /></Color>.
* When installed on the **Reverse Time Boosting Engine**, after the structure is formed this hatch's GUI can be opened to adjust the detection temperature range.
* When installed on the **Time Space Distorter**, the nodes in the structure are used for role assignment. The valid roles are Pulse Switch, Infinity Meter, Hypogen Meter and Spacetime Meter, one of each. After forming the structure, pause production or surveying and right-click each node to assign its **Node Mode**; choose **Unassigned** before changing roles; leave extra nodes **Unassigned**.

## Time Space Distorter Node Roles

* **Pulse Switch**: receives a rising-edge pulse on the front. It starts surveying the next unfinished chord, merges for production after all chords are done, and during the periodic reroll (after all three chord fluids have been empty for 12 game ticks) a new rising edge rerolls the spectrum, resumes the machine and starts the next survey. No new production recipe is started when the cycle becomes due; a recipe already running finishes normally first (it is not interrupted), then the machine pauses until the reroll completes and resumes it.
  The Pulse Switch can be driven directly by a continuously strobing redstone clock: the machine ignores pulses while busy, while a recipe is running, or before the three inputs have been empty for 12 ticks, so no extra gate signal is required.
* **Infinity Meter / Hypogen Meter / Spacetime Meter**: emit a signal on the front; when a node faces south, the matching LV Huge Input Hatch sits directly to its east. They request the corresponding chord's production dose via the signal strengths below and output 14 while rerolling.

## Meter Modes and Redstone Signal

* Metering dose modes: Auto 100 + 10 mB, 10 mB only, and 100 mB only. Auto fills the hundreds digit first, then the tens digit.
* Signal strength on a meter node's front: 0 stop supply; 1 input 10 mB; 4 input 200 mB; 7 input 400 mB; 10 input 600 mB; 13 input 800 mB; 15 input 100 mB; 14 recover old fluid (during rerolling).
* During the reroll window, the Time Space Distorter automatically empties Infinity, Hypogen and Spacetime from its LV Huge Input Hatches, so external recovery is no longer required; meter nodes still output 14 and stop normal supply.
* Node hints: the Pulse Switch receives a rising-edge pulse on the front; a Meter emits its signal on the front and requires the matching LV Huge Input Hatch directly to its right.
