---
navigation:
  title: Planetary Ionisation Convergence Tower
  icon: planetary_ionisation_convergence_tower
  parent: controller/multiblock_controller.md
  position: 10
item_ids:
  - planetary_ionisation_convergence_tower
---

# Planetary Ionisation Convergence Tower

<BlockImage id = "planetary_ionisation_convergence_tower" scale = "8"/>


* Only coils of Titan-grade or higher may be used;
* The operational cycle lasts 3 seconds;
* If energy continues to enter whilst the internal energy buffer is full, an explosion of radius 100 blocks will occur centred on the machine, and will dissipate an amount of energy in the wireless power grid equivalent to 1,024 times the instantaneous pulse energy of the coil;
* At the start of the operational cycle, an _instantaneous_, extremely high-power EU pulse (1 tick) is injected into the internal energy buffer, followed by a smooth _discharge_ of lower power into the buffer for the remainder of the cycle;
* After the pulse ends, the internal energy buffer will output power to the external environment via the power bay/laser source bay:
* The Stellar Thermodynamic Container tier affects the internal energy buffer capacity:
> Basic: 890,000,000,000,000 EU \
> Advanced: 132,000,000,000,000,000 EU\
> Ultimate: 1,570,000,000,000,000,000 EU
* Coil tier affects the type of fluid consumed, the consumption rate per cycle, and power generation
> Titan Steel to Exquisite Gold: <Color color="#55FFFF"><FluidLink id="gtceu:rhenium" /></Color> 73,728 mB, <Color color="#55FFFF"><FluidLink id="gtceu:ice" /></Color> 8 KB, <Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk2" /></Color> 2×10⁻⁴ units \
> Naquadriatic_Taranium to Star Metal: <Color color="#55FFFF"><FluidLink id="gtceu:promethium" /></Color> 36,864 MB, <Color color="#55FFFF"><FluidLink id="gtceu:liquid_helium" /></Color> 4 KB, <Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk4" /></Color> 1×10⁻⁴ units \
> Infinity to Eternity: <Color color="#55FFFF"><FluidLink id="gtceu:crystalmatrix" /></Color> 9216 MB, <Color color="#55FFFF"><FluidLink id="kubejs:gelid_cryotheum" /></Color> 1 KB, <Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk6" /></Color> 2.5×10⁻⁵ units \
>
> | Coil Tier             | Instantaneous(A MAX)  | Discharge(A MAX)  |
> |-----------------------|-----------------------|-------------------|
> | Titan Steel           | 4,096                 | 16                |
> | Adamantine            | 32,768                | 128               |
> | Naquadriatic_Taranium | 524,288               | 256               |
> | Star Metal            | 4,194,304             | 2,048             |
> | Infinity              | 8,388,608             | 4,096             |
> | Hypogen               | 67,108,864            | 32,768            |
> | Eternity              | 268,435,456           | 131,072           |
* Right-click to insert one into the machine via the handheld <Color color="#55FFFF"><ItemLink id="gtmthings:creative_laser_hatch"/></Color> to activate special overclocking mode:
> The operating cycle is reduced to 1s; all energy is output directly to the wireless grid, and the maximum single-shot output current is increased to 64A MAX+16, regardless of coil level and internal buffer
* Material consumption and types at this time are:
> <Color color="#55FFFF"><FluidLink id="gtceu:miracle" /></Color> 10mB, <Color color="#55FFFF"><ItemLink id="kubejs:hyperdimensional_drone" /></Color> 1x10^(-6) units
* **Note**: If the host is removed, the special overclocking mode will be reset and the Creative Laser Hatch will not be returned.