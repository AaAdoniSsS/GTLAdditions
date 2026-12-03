[简体中文](README.zh.md)

<div align="center">
# GTLAdditions
</div>

> [!TIP]
> GTLAdditions is a mod which adds some new recipes and macthines to `GregTech Leisure`
> 
> You can load it in your GTL with **Newest** core!
> 
> ***Follow the license agreement if you don't want to become jerk***

## Introduction

This mod is developed based on the `GregTech Leisure`. On the basis of this Modpacks, many new ideas have been added. While retaining the original hardcore technology framework, it incorporates a large number of innovative designs and balanced optimizations, aiming to bring players a smoother and more strategic automation experience.

## Requirement

- GTLCore  `Version >= 1.2.3.3-fix5` [Github](https://github.com/GNSW/GTLCore)
- Kotlin For Forge `Version >= 4.11.0` [Curseforge](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge) [Modrinth](https://modrinth.com/mod/kotlin-for-forge)
- Java `Version >= 21`

## Install

First,Download `GregTech Leisure` [here](https://pan.quark.cn/s/d13f899cdab5#/list/share) or [here](https://www.curseforge.com/minecraft/modpacks/gregtech-leisure),and install it with your Minecraft Launcher

Second delete `GTLCore` and install the newest one,you can find it in [here](https://github.com/GNSW/GTLCore), install `Kotlin For Forge` at the same time on [here](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge) or [here](https://modrinth.com/mod/kotlin-for-forge)

Finally, add this mod to `/mods` folder

Enjoy Your GregTech Leisure experience! ~~you may see these machines after you don't want to play GregTech Leisure anymore~~

## Recommend the JVM parameter

> -Xms4G -XX:+UseG1GC -XX:+ParallelRefProcEnabled -XX:+AlwaysPreTouch -XX:+PerfDisableSharedMem -XX:G1HeapWastePercent=8 -XX:G1MixedGCCountTarget=6 -XX:G1ReservePercent=10 \
> -XX:+UseCompactObjectHeaders (if you use Java25)

## Features

### Multiblock Machines

This mod added many better machines to replace original machines

| Machines                                    | Recipes                                                                                             | Usage                                                                                                                                                                                                                                                        |
|---------------------------------------------|-----------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Floating Light Deep Space Industrial Vessel | run recipes from `plants`                                                                           | General                                                                                                                                                                                                                                                      |
| Atomic Transmutation Core                   | Transmutation Block Conversion                                                                      | Work as `Block Conversion Room` but more efficient                                                                                                                                                                                                           |
| Lucid Etchdreamer                           | Photon Matrix Etch                                                                                  | Work as `Dimensional Focus Engraving Array` but no use `Photoresist` , `Computation Power` and `Research Data`                                                                                                                                               |
| Astral Convergence Nexus                    | Space Assembler Module                                                                              | Work as `Space Assembler Module`                                                                                                                                                                                                                             |
| Nebula Reaper                               | Space Miner Module *and* Space Drilling Module                                                      | Work as `Space Miner Module` *and* `Space Drilling Module` but use multi recipe logic                                                                                                                                                                        |
| Arcanic Astrograph                          | Cosmos Simulation                                                                                   | Work as `Eye of Harmony` but more efficient                                                                                                                                                                                                                  |
| Arcane Cache Vault                          | Packer                                                                                              | Work as `Packer` but use multi recipe logic                                                                                                                                                                                                                  |
| Draconic Collapse Core                      | Aggregation Device                                                                                  | Work as `Aggregation Device` with more parallel, can use HugeInputHatch and ME Pattern Buffer                                                                                                                                                                |
| Titan Crip Earthbore                        | Tectonic Fault Generater                                                                            | Produce `Bedrock dust`                                                                                                                                                                                                                                       |
| Biological Simulation Laboratoy             | Biological Simulation                                                                               | Produce resources from entities with `world data`,`swords` and `spawn egg`                                                                                                                                                                                   |
| Dimensionally Transcendent Chemical Plant   | Large Chemical Reactor                                                                              | Work as `Large Chemical Reactor` but use multi recipe logic                                                                                                                                                                                                  |
| Quantum Syphon Martix                       | Voidflux Reaction                                                                                   | Produce `Air` series                                                                                                                                                                                                                                         |
| Fuxi Bagua Heaven Forging Furnace           | Stellar Lgintion *and* Chaotic Alchemy *and* Molecular Deconstruction *and* Ultimate Material Forge | Stellar Lgintioncan can Transmute some kinds of`Gas`or`Liquid` into `Plasma`, Chaotic Alchemy as `Alloy Blast Smelter` but output `Liquid`, Molecular Deconstruction can extraction some `dust` (It couldn't be extracted directly originally) into `Liquid` |
| Antientropy Condensation Center             | Antientropy Condensation                                                                            | Work as `Cooling Tower` but no use `Liquid Helium`                                                                                                                                                                                                           |
| Taixu Turbid Array                          | Chaos Weave                                                                                         | Produce `Scrap Box` `UU Amplifier` *and* `UU Matter`                                                                                                                                                                                                         | 
| Inferno Cleft Smelting Vault                | Pyrolyse Oven *and* Cracker                                                                         | Work as `Large Pyrolyse Oven` *and* `Large Recycler` and use multi recipe logic                                                                                                                                                                              |
| Skeleton Shift Rift Engine                  | Decay Hastener, Fusion Reactor *and* Particle Collision                                             | Work as `Decay Hastener`, `Fusion Reactor` *and*`Super Particle Collider` but more efficient                                                                                                                                                                 |
| Recursive Reverse Forge                     | Dimensionally Transcendent Smelting and Stellar Thermal Smelting                                    | Work as `Dimensionally Transcendent Plasma Forge` but more efficient                                                                                                                                                                                         |
| Time Space Distorter                        | Quantum Manipulator and Deep Chemical Distortion                                                    | Work as `Quantum Field Transformer` and `Deep Chemical Distorter` but more efficient                                                                                                                                                                         |
| Planetary Ionisation Convergence Tower      | null                                                                                                | Alternative options for power generation at UHV and beyond                                                                                                                                                                                                   |
| Primordial Evolution Nexus                  | Evolution Of Primordial                                                                             | Work as `Wood Distillation Plant` and `Petrochemical Plant` but more efficient                                                                                                                                                                               |    
| Biosphere III                               | Greenhouse and Fishground                                                                           | Work as `Large Greenhouse` and `Fish Ground` but use multi recipe logic                                                                                                                                                                                      |
| Space Elevator MKII                         | Space Elevator                                                                                      | Work as `Space Elevator` but has more available slot for module                                                                                                                                                                                              |

- The input upper limits of `Gaseous Hydrogen` and `Gaseous Helium` for the `Eye of Harmony` have been restricted to 10,000,000,000 mB

### Multiblock Machine Part

| Hatch                                             | General                                                                                                                        |
|---------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------|
| Laser Hatch                                       | A larger laser Hatch than the original version , The ampere is `16777216A` *and* `67108863A`                                   |
| Wireless Laser Hatch                              | Similar with `Laser Hatch` but No wiring is required                                                                           |
| Huge Output Dual Hatch                            | Similar with `Huge Input Dual Hatch` but with a larger capacity                                                                |
| Huge Steam Input Hatch                            | Like Large Steam Input Hatch . Raise the steam multiblock recipe restriction to **HV** *and* The duration taken becomes **1t** |
| Super Input Dual Hatch                            | Similar to `Huge Input Dual Hatch` , but with more input space                                                                 |
| Spectral Analysis Hatch                           | Enhanced Integrated Ore Processor and Advanced Integrated Ore Processor                                                        |
| Transmutation Bus Hatch                           | Used on Atomic Transmutation Core , Door of Creation and Creative Aggregator                                                   |
| Ventiane Transcription Node                       | Output red stone signal for Catalytic Cascade Array and Reverse Time Boosting Engine                                           |
| Cloud Computation / Research Data Hatch / Machine | More advanced computation / research data systems                                                                              |

In addition, there are also some defiled Part

- `WirelessOpticalDataHatch` *and* `WirelessOpticalComputationHatch` allow Multiblock Machine **sharing**
- `AutoConfigurationMaintenanceHatch` series also allow Multiblock Machine **sharing** *And* There is a slot where different items can be stuffed to obtain different bonuses
- `Weather Control` now features a new operating mode that can summon lightning
- The minimum number of High Energy Mechanical Block required for `Active Transformer` has been removed
- `Fission Reactor` now have greater explosive power

### Recipe

- Many simplified recipes have been added, which can help optimize large-scale production lines. Please learn to use **`jei`** to find recipes. If this recipe is added by `GTLAdditions`, there will be a prompt to explain(So you can often look through jei in your daily life. You will always find some new recipes)
- The addition of brand-new SOC chips and wafers enables more efficient circuit production

For further information, please consult the in-game GTLAdditions guide.

## Third-Party Notices

The cross-recipe thread engine under `integration/engine` originates from the GTLModular project and is distributed under the MIT License. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for details.

