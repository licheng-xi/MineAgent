# MineAgent

MineAgent 是用于 Minecraft Java 版单人生存的 Fabric 客户端模组。模型根据位置、物资、地形和威胁选择下一步目标，客户端按游戏刻执行移动与交互，并记录结果供模型复核。

**当前版本 0.2.3** 支持寻路、采木、搭建临时庇护所、挖掘台阶和矿道、合成部分工具、使用熔炉及耕种。当前仅支持未开放局域网的单人生存主世界，尚未实现自主通关。

## 快速开始

1. 准备 Minecraft Java 26.3、Fabric Loader 0.20.1、Fabric API 0.165.2+26.3 和 Java 25。
2. 下载 [MineAgent 0.2.3](dist/MineAgent-0.2.3-mc26.3.jar)，放到对应实例的 `mods` 目录，重启游戏。
3. 在测试世界里站稳，关闭游戏菜单。按 **End** 开启模型协同，按 **F8** 随时停止。按 **F9** 可以单独测试百格移动。
4. 在项目根目录用 Python 3.10 或更新版本读取状态。将示例路径换成当前实例的 `mineagent` 目录。

```powershell
$stateDir = 'D:\Minecraft\MyInstance\mineagent'
python agent.py --folder $stateDir --brief context
python plan.py --folder $stateDir "survey / align"
```

模组通过本地文件接收目标，不会自行连接模型。操作会改变地形和物资，建议先备份存档。停止控制后请自行暂停游戏。

## 从源码构建

在 Windows PowerShell 中指定已安装的游戏实例和 JDK 目录。构建脚本使用本地的游戏依赖并运行 Java 测试，最后输出生成的 JAR 路径。

```powershell
.\build.ps1 -VersionFolder 'D:\.minecraft\versions\26.3-Fabric 0.20.1' -Jdk 'D:\jdk-25'
python -B -m unittest discover -s test
```

在 [使用说明](使用说明.md) 中查看完整指令、停止条件、跨会话恢复和本地回放方法。
