# Third-Party Notices

GTLAdditions 自身以 **LGPL-3.0** 发布（见根目录 `LICENSE`）。下列第三方代码随本仓库分发，遵循各自的许可。

## Cross-Recipe Thread Engine（跨配方线程引擎）

- **来源**：GTLModular（`com.gtlmodular`）`gto-rewrite-511` 分支，版本 `0.3.562`
- **许可**：**MIT License**（原文见下）
- **位置**：`src/main/java/com/gtladd/gtladditions/integration/engine/`
- **移植文件（21 个）**：
  `AutoRecipePatternCompat`、`BatchDiagnostics`、`BatchFinder`、`BatchIo`、`BatchLedger`、`BatchSupport`、`BatchWatchdog`、`ConcurrentRecipeEngine`、`CrossRecipeTrait`、`EnergyBufferHandler`、`HostTableRule`、`IBatchLogicOwner`、`IThreadBatchLogic`、`IThreadedRecipeMachine`、`LockRecipeSupport`、`RecipeCharge`、`RecipeMerger`、`RecipePrefetchQueue`、`Thread`、`ThreadedRecipeLogic`、`ThreadWakeSweeper`
- **本仓库新增**：`EngineConfig`（本项目自己的开关门面，不属于原项目）

### 本仓库对该代码的修改

- 包名由 `com.gtlmodular.common.machine.engine` 迁至 `com.gtladd.gtladditions.integration.engine`；
- 移除对 GTLModular 专属类的依赖：`fuel` 包（`AccelerateHatchLogic` / `ExtendedOverclockLogic`）、`IThreadHatchPart`、`IdleTableFollow`、`IIndependentThreadHost`、`ThreadedJadeOutputs`、`NanochipRecipeOutputs`、`GTLModularConfig`；
- 线程数来源改为本项目的 `IThreadedRecipeMachine`；
- 日志改用 `org.gtlcore.gtlcore.GTLCore.LOGGER`；
- 配方修饰改走本项目的 `FastRecipeModify`；
- 候选的「配方表归属」判断抽成 `IBatchLogicOwner.acceptsType`，以便支持本项目的复合配方表 `MultiGTRecipeType`；
- 删除 `NanochipRecipeTypes` 相关的表规则分支。

修改后的移植代码仍按 **MIT** 分发；本仓库其余部分按 **LGPL-3.0** 分发。

---

## MIT License

Copyright (c) the GTLModular authors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
