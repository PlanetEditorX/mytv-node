# AGENTS.md · MyTV-IPTV（mytv-node）

给在本仓库工作的编码助手 / 贡献者的常驻约定。**优先级高于个人习惯。**

## 测试约定（硬性）

1. **每次编译出包后必须实机回归**：按 `docs/测试说明.md` 第 6 节 P0 冒烟清单逐条跑，结果写具体数字（项数 / 逐台顺序 / EPG 覆盖率 x/y），不写「正常」。
2. **功能增删改，用例同步改**（同一笔提交内完成）：
   - 新增功能/设置项 → 在对应模块**续编号**新增 TC（≥1 正向 + ≥1 边界）。
   - 修改行为/默认值/排序 → **修改**对应用例的步骤与预期，更新「最近实测」。
   - 删除功能 → 删除或用删除线归档对应 TC，注明删除版本。
   - 修 Bug → 补一条回归用例。
   - 改数据结构/配置迁移 → 补「老版本→新版本」迁移用例。
3. **先验证后发布**：P0 未全绿不许打 tag / 发 Release。只做到「编译通过」不算完成。
4. 提交信息里注明：`测试：已按 docs/测试说明.md 跑 TC-xxx，结果 …`。

## 环境速记

- 实机 `192.168.1.11:5555`（aarch64，Android 9，**只支持 armeabi-v7a 包**）；构建机 `root@192.168.1.190`（源码 `/root/build/mytv-node-src`，勿重 clone）。
- 本机 Shell 是 **PowerShell**；本机 adb 37 与设备 push/pull 不兼容 → **推/拉文件走 190**（190 用 `/usr/bin/adb` 34）。
- 设备 root 为 `phh-su`：`adb shell "su -c '<cmd>'"`。
- 应用调试接口：`http://192.168.1.11:10481/api/configs`、`/api/logs`，头 `X-Auth-Token`（token 读 `/data/data/com.mytvnode.app/files/access-token.txt`）。
- PowerShell UTF-8：先 `. D:\temp\utf8.ps1`；`.ps1` 存 UTF-8 **带 BOM**。
- 硬约束：**不主动 `adb uninstall`**；清 `shared_prefs` 前先备份。

## 关键实现点（改前先看）

- 频道链路：`IptvRepository.getChannelGroupList` → 相似合并 → hybrid → hideChannels → 分组隐藏。聚合模式走 `MainViewModel.loadAggregateChannels()`。
- 聚合三要素：`Configs.iptvAggregateMode`、`Configs.aggregateDefaultChannels()`、`AggregateChannelProcessor.merge()`（presetOrder + naturalOrderKey 两级排序）。
- 频道名两层：`standardChannelName()` 产出归一化键（稳定，用于合并/清单/EPG 索引），`standardDisplayName()` 只管上屏；**改显示别动键**。
- 配置默认值：`Configs` 用 `SP.getXxx(key, default)`，默认值只对「没存过该 key」生效；做默认值迁移用 `SP.contains` 区分「未设置」与「主动清空」。

详细用例与环境见 `docs/测试说明.md`。
