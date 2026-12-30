---
navigation:
  title: 万象转录节点
  icon: vientiane_transcription_node
  parent: part/machine_part_index.md
  position: 10
item_ids:
  - gtladditions:vientiane_transcription_node
---

# 万象转录节点

<BlockImage id="gtladditions:vientiane_transcription_node" scale="4" />

* 可以安装在<Color color="#55FFFF"><ItemLink id="gtladditions:catalytic_cascade_array" /></Color>、<Color color="#55FFFF"><ItemLink id="gtladditions:reverse_time_boosting_engine" /></Color>模块和<Color color="#55FFFF"><ItemLink id="gtladditions:time_space-distorter" /></Color>上。
* 安装在**逆时助推引擎**时，结构成型后可以打开该仓室 GUI 调节检测温度范围。
* 安装在**时空扭曲者**时，结构中的节点用于分配角色；有效角色为脉冲切换、无尽计量、海珀珍计量、时空计量四种，每种最多一个。结构成型后请先暂停生产或测绘，再右键各节点分配“节点模式”；更换角色前请先选择“未分配”；多余的节点保持“未分配”即可。

## 时空扭曲者节点角色

* **脉冲切换**：正面接收上升沿脉冲。存在未完成弦时启动下一条未完成弦的测绘；全部测完后触发合图生产；周期到期进入换谱、三路连续空仓 12 个游戏刻后，再收到一次上升沿会重掷新弦谱、自动恢复机器运行并开始下一轮测绘。到期时不再启动新的生产配方；正在运行的配方会先自然完成（不打断），随后机器暂停；换谱完成后自动恢复运行。
  脉冲切换可直接接入持续频闪的红石时钟：机器忙碌、配方运行中或空仓未满 12 刻时会自动忽略脉冲，不需要额外的门控信号。
* **无尽计量 / 海珀珍计量 / 时空计量**：正面发信；节点朝南时，对应的 LV巨型输入仓紧贴节点东侧。用于通过信号强度请求对应弦的生产剂量；换谱时输出强度 14。

## 计量档位与红石信号

* 计量档位：自动 100 + 10 mB、仅 10 mB、仅 100 mB。自动档先补百位，再补十位。
* 计量节点正面的信号强度：0 停止供液；1 输入 10 mB；4 输入 200 mB；7 输入 400 mB；10 输入 600 mB；13 输入 800 mB；15 输入 100 mB；14 抽回旧液（换谱时输出）。
* 换谱窗口内，时空扭曲者会自动清空其 LV巨型输入仓里的无尽、海珀珍、时空液体，外部回收不再是必需；计量节点仍会输出 14 并停止正常供液。
* 节点提示：脉冲切换节点“正面接收上升沿脉冲”；计量节点“正面发信，右侧紧贴LV巨型输入仓”。
