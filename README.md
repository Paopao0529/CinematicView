# 电影视角 Cinematic View

**挂机时自动切到环绕玩家的电影机位。** 长时间不操作后，镜头从人物面部慢慢退开、绕着你转圈，配上电影黑边、飘动的萤火虫和聊天字幕；鼠标一动立刻回到第一人称。睡觉、打开容器界面也有各自的机位。

- 支持版本：**Minecraft 26.3**
- 加载器：**Fabric**（Fabric Loader 0.20.1+）
- 前置：**Fabric API**
- 运行环境：**纯客户端**（服务端不用装，别人看不到你的机位变化）
- 开源协议：**MIT**

---

## 特性

- **挂机触发**：默认 5 秒无操作（不按键、不动鼠标、不转视角）后进入电影视角；窗口切到后台也算挂机。
- **进入动画**：镜头从脸前起镜，沿外推弧线边后退边绕到环绕位，全程视线锁在人物脸上。
- **环绕机位**：以玩家为中心，半径 4.5 格、高 0.4 格缓慢绕圈，带轻微上下漂浮（sway）。
- **多分镜**：每 12 秒在「环绕玩家」与「环绕附近一只生物（含其他玩家）」之间交替；中心点取切镜瞬间的位置，目标走开也把这 12 秒播完；没有可切换的生物时不重放过渡，画面连续。
- **容器机位**：打开合成台、熔炉系、箱子、木桶、潜影盒、漏斗、发射器等容器界面满 6 秒后，镜头贴到头部右后方（右 2.0 / 后 0.6 / 高 0.35 格），画面同时有玩家背影和方块，原版界面照常可用。
- **睡觉机位**：躺上床立刻切环绕机位，头顶飘 4 个逐渐变淡的白色 Z；按 Shift 或空格起床。
- **电影画面**：2.39:1 黑边（打开任何界面自动收起）、黑夜萤火虫（同屏最多 3 只）、玩家聊天字幕（居中、淡入淡出、按字数停留）。
- **退出动画**：任何键鼠操作后，镜头沿直线收回眼部，速度是进入时的两倍，最后一帧正好落在眼睛上，不跳变。
- **世界照常运行**：电影视角期间关掉「失焦暂停」，实体渲染距离在 2 秒内逐步爬升，远处生物照常实时刷新；退出时全部还原。
- **受击退出**：可关；另有安全模式（血量 ≤ 8 时不进入）。

## 安装

1. 安装 Minecraft 26.3 + Fabric Loader 0.20.1 或更新。
2. `mods/` 里放入 **Fabric API**（`fabric-api-0.167.0+26.3.jar` 或更新）。
3. 把 `电影视角-CinematicView-1.9.30-fabric-26.3.jar` 放进 `mods/`。
4. 启动游戏。第一次进世界会生成 `config/cinematicview.properties`。

## 配置

`config/cinematicview.properties`，纯文本键值对，**改完重启游戏生效**。只保留 8 个常用开关，机位与画面参数固定写在代码里：

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 总开关：是否开启电影视角（全局） |
| `workstationCinematic` | `true` | 打开容器界面（合成台、熔炉、箱子、木桶等）后是否切到第三人称 |
| `sleepCinematic` | `true` | 睡觉时是否切到电影视角 |
| `idleCinematic` | `true` | 挂机时是否切到电影视角 |
| `idleSeconds` | `5` | 无操作多少秒后进入（3–600） |
| `subtitlesEnabled` | `true` | 电影视角里是否把玩家聊天显示成字幕 |
| `firefliesEnabled` | `true` | 电影视角里是否出现萤火虫（只在黑夜出现） |
| `firefliesCount` | `5` | 同屏萤火虫数量（3–12，越界自动夹紧） |

旧版本的配置文件（缺少 `firefliescount` / `idlecinematic`）会在启动时自动重写为这份精简版。

## 兼容性

- 只针对 **26.3**；26.4 起若相机或 GUI 管线再改需要重新适配。
- 与光影共存正常。
- 与改写相机的模组（自由视角、越肩视角等）可能互相覆盖，后加载的生效。
- 纯客户端效果，不写存档、不碰服务端，删掉 jar 即恢复原版。

## 从源码构建

需要 **JDK 25** 与 **Gradle 8.14+**（Loom 1.17）。仓库里没有提交 gradle wrapper 的二进制 jar，先在工程根目录生成一次，之后就能用 `./gradlew`：

```bash
gradle wrapper --gradle-version 8.14   # 只需第一次
./gradlew build                        # 产物在 build/libs/
./gradlew runClient                    # 开发客户端
```

26.3 客户端已不再混淆，`build.gradle` 里用 `loom.officialMojangMappings()` 即可直接对上源码里的类名与方法名，不需要 refmap。

## 目录结构

```
src/main/java/com/cinematicview/
  CinematicCameraController.java   状态机 + 分镜 + 机位计算
  CinematicViewConfig.java         8 项配置
  CinematicLetterbox.java          电影黑边
  CinematicFireflies.java          萤火虫
  CinematicSubtitles.java          聊天字幕
  CinematicLyrics.java             歌词字幕（反射读 MuoniumPlayer，可选）
  CinematicSleepText.java          睡觉头顶 ZZZ
  CinematicRenderGuard.java        渲染/模拟距离护栏
  CinematicEntityBoost.java        失焦不暂停 + 实体渲染距离
  mixin/                           相机、聊天、GUI 三个注入点
```

## 开源协议

MIT License，Copyright (c) 2026 Paopao0529，见 [LICENSE](LICENSE)。欢迎提 Issue / PR，二次开发与整合包收录均可，保留版权声明即可。

## 反馈

- 源码仓库：<https://github.com/Paopao0529/CinematicView>
- 问题反馈：<https://github.com/Paopao0529/CinematicView/issues>
- 下载：<https://github.com/Paopao0529/CinematicView/releases>

游戏版本、光影、其他相机类模组的兼容问题，请附上 `logs/latest.log` 与截图。