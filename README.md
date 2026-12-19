<h1 align="center">BB-BOX</h1>

<p align="center"><strong>面向 Bird Bath 等观影眼镜的 Android 手机 3D / 2D 视频播放器</strong></p>

<p align="center">
  <a href="https://github.com/cnbright/BB-BOX/releases/download/v1.2.2/BB-BOX-1.2.2.apk"><strong>下载 Android 版 · v1.2.2</strong></a>
  · <a href="https://github.com/cnbright/BB-BOX/releases/tag/v1.2.2">版本说明与校验文件</a>
  · <a href="docs/使用指南.md">使用指南</a>
  · <a href="docs/开发指南.md">从源码构建</a>
</p>

戴上眼镜看电影，手机就是触控板。用 USB-C 连接手机和眼镜后，眼镜显示媒体库和影片。手指在手机上滑动即可移动指针，轻触选片，长按返回。看电影时，可以直接在手机上调整进度、音轨和字幕。

![BB-BOX 眼镜端首页，深海鲸鱼背景和示例影片的续播进度](docs/screens/abyss-home.png)

## 软件预览

<table>
  <tr>
    <th width="28%">手机触控板</th>
    <th width="28%">画面设置</th>
    <th width="44%">双眼输出与校准</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/screens/abyss-phone.png" alt="手机触控板和 2D / 3D 快捷切换" width="100%"></td>
    <td align="center"><img src="docs/screens/settings.png" alt="首页续播、模拟瞳距、缩放和输出设置" width="100%"></td>
    <td align="center">
      <img src="docs/screens/abyss-sbs.png" alt="3840 × 1080 左右双屏输出" width="100%"><br>
      <sub>左右双屏 · 每眼 1920 × 1080</sub><br><br>
      <img src="docs/screens/calibration.png" alt="双眼校准图中的左右标记和同心圆" width="100%"><br>
      <sub>双眼校准</sub><br><br>
      <img src="docs/screens/abyss-start.png" alt="关闭首页续播后的媒体库" width="100%"><br>
      <sub>关闭首页续播后的媒体库</sub>
    </td>
  </tr>
</table>

以上为 Android 模拟器截图，首页片名和进度为示例。开启 3D 输出后，动态鲸鱼、海水和菜单具有不同的视觉深度。

## 开始观影

1. **安装应用**。下载 [BB-BOX 1.2.2 APK](https://github.com/cnbright/BB-BOX/releases/download/v1.2.2/BB-BOX-1.2.2.apk)，安装到 Android 9 或更高版本的手机上。
2. **连接眼镜**。手机需支持 USB-C 视频输出，连接线需能传输视频。打开 BB-BOX，确认手机显示「外屏已连接」。没有眼镜时也可以在手机上预览。
3. **选择影片**。点「本地视频」打开文件或添加文件夹，或点「局域网」浏览电脑、NAS 上的 SMB 共享。
4. **选择播放格式**。普通影片选「2D」，左右排列的立体片源选「3D 左右」。看立体画面时，在眼镜上开启 3D 模式，并确认应用显示「左右双屏」。

> **眼镜切回 2D 后仍看到两个画面？** 点手机上的「切到 2D」。应用会从左右片源中取一个视角全屏显示，保留片源格式和进度。若眼镜切换时会同时从超宽分辨率回到普通分辨率，自动输出模式可跟随切换。

## 主要功能

| 功能 | 用法 |
| --- | --- |
| 2D 与立体视频 | 支持普通平面视频、半宽和全宽左右 3D（SBS）。可分别选择片源格式和眼镜输出方式 |
| 180° / 360° 全景 | 支持左右格式的等距柱状投影片源。单指环视，双指缩放，轻点准星回正 |
| 手机遥控 | 快进或快退 10 秒、拖动手机进度条时，眼镜画面保持干净。轻触触控板可调出菜单 |
| 局域网播放 | 自动发现 SMB 设备，也可手动添加 SMB2 / SMB3 共享，直接播放电脑或 NAS 上的视频 |
| 画面调整 | 调整缩放、模拟瞳距、左右眼顺序，利用校准图检查双眼画面 |
| 断点续播 | 从「最近播放」继续观看。可在「画面设置」关闭首页续播，隐藏片名与进度，保留历史记录 |

## 兼容性与数据

- 独立双屏需要 Android 将眼镜识别为可用的外接显示器。支持的分辨率、解码格式和流畅度取决于手机、连接线、眼镜和片源。3D 观影需要眼镜支持左右格式。
- 双屏和切换逻辑已在 Android 模拟器上验证。雷鸟 GT 标准版 USB 头控为实验功能，默认关闭。尚未用实体 GT 验证头控和光学融合效果，其他型号的兼容性也需实测。
- 应用只读取你选择的文件、文件夹和网络共享。播放记录与设置保存在手机上。共享密码默认只在当前进程中保留，勾选保存后才会加密写入。

[使用指南与连接排查](docs/使用指南.md) · [开发与构建](docs/开发指南.md) · [测试记录](docs/测试记录.md) · [素材与依赖](docs/素材说明.md)

## 开源协议

BB-BOX 项目代码采用 [MIT 许可证](LICENSE)。第三方组件保留各自的许可证，详见[第三方声明](app/src/main/assets/third_party_notices.txt)和 [Gradle Wrapper 许可证](gradle/wrapper/LICENSE)。

## 赞赏

如果你喜欢 BB-BOX，欢迎扫码赞赏，支持后续开发。

<p align="center">
  <img src="docs/support.png" alt="BB-BOX 微信赞赏码" width="280">
</p>
