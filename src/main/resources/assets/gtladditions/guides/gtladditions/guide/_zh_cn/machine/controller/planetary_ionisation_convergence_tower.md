---
navigation:
  title: 行星电离汇流塔
  icon: planetary_ionisation_convergence_tower
  parent: controller/multiblock_controller.md
  position: 10
item_ids:
  - planetary_ionisation_convergence_tower
---

# 行星电离汇流塔

<BlockImage id = "planetary_ionisation_convergence_tower" scale = "8"/>

* 只能使用泰坦钢及以上等级的线圈
* 每3s为一次工作周期
* 如果内部能量缓存已满后仍然有能量进入将会以机器为中心产生一次半径100格的爆炸，且会在无线电网中扣除等价于1024倍线圈瞬时脉冲能量的能量
* 在工作周期开始时会产生一次*瞬时*极高功率EU脉冲（1tick）至内部能量缓存中，然后在剩余时间内以较低功率平滑*放电*至内部能量缓存中
* 在脉冲结束后内部能量缓存会通过动力仓/激光源仓向外界输出电量
* 恒星热力容器等级影响内部能量缓存量
> 基础：890,000,000,000,000 EU \
> 高级：132,000,000,000,000,000 EU\
> 终极：1,570,000,000,000,000,000 EU
* 线圈等级影响消耗的流体种类和一个周期内的消耗量以及发电量
> 泰坦钢至精金：<Color color="#55FFFF"><FluidLink id="gtceu:rhenium" /></Color> 73,728mB，<Color color="#55FFFF"><FluidLink id="gtceu:ice" /></Color> 8KB，<Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk2" /></Color> 2x10^(-4)个 \
> 超能硅岩-塔兰至星辉：<Color color="#55FFFF"><FluidLink id="gtceu:promethium" /></Color> 36,864mB，<Color color="#55FFFF"><FluidLink id="gtceu:liquid_helium" /></Color> 4KB，<Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk4" /></Color> 1x10^(-4)个 \
> 无尽至永恒：<Color color="#55FFFF"><FluidLink id="gtceu:crystalmatrix" /></Color> 9,216mB，<Color color="#55FFFF"><FluidLink id="kubejs:gelid_cryotheum" /></Color> 1KB，<Color color="#55FFFF"><ItemLink id="kubejs:space_drone_mk6" /></Color> 2.5x10^(-5)个 \
> 
> | 线圈种类    | 瞬时(A MAX)   | 放电(A MAX) |
> |---------|-------------|-----------|
> | 泰坦钢     | 4,096       | 16        |
> | 精金      | 32,768      | 128       |
> | 超能硅岩-塔兰 | 524,288     | 256       |
> | 星辉      | 4,194,304   | 2,048     |
> | 无尽      | 8,388,608   | 4,096     |
> | 海珀珍     | 67,108,864  | 32,768    |
> | 永恒      | 268,435,456 | 131,072   |
* 通过手持<Color color="#55FFFF"><ItemLink id="gtmthings:creative_laser_hatch"/></Color>右键塞入一个到机器中, 开启特殊超频模式
> 工作周期缩短至1s，所有能量均直接输出至无线电网且最大单次输出电流提升到64A MAX+16，无视线圈等级和内部缓存
* 此时的材料消耗量和种类为
> <Color color="#55FFFF"><FluidLink id="gtceu:miracle" /></Color> 10mB，<Color color="#55FFFF"><ItemLink id="kubejs:hyperdimensional_drone" /></Color> 1x10^(-6)个
* **注意**: 若将主机拆除后特殊超频模式会重置且不会返还创造模式激光靶仓