# SheepSolver

羊了个羊牌局推理助手。解析牌局并生成可在浏览器中查看的逐步解题页面。

![解题页面预览](images/guide-level-2.png)

## 准备工作

- Windows 电脑和微信电脑版
- Java 21 运行环境
- 从 [Releases](../../releases/latest) 下载 `sheep-solver.jar`

打开终端，输入 `java -version`，确认正在使用 Java 21。下面的命令需要在 JAR 文件所在目录执行。

> [!IMPORTANT]
> 程序需要通过本地代理解析 HTTPS 流量，并在 Windows 的**本地计算机**证书库中安装根证书。信任根证书会影响该计算机上的其他用户和应用；请只安装自己信任的证书，妥善保管生成的密钥库和密码，不要公开或分享密钥文件。

## 1. 首次启动

在终端进入 JAR 所在目录，运行：

```bash
java -jar sheep-solver.jar
```

首次启动时，按照提示设置并确认 **MITM CA 密钥库密码**，密码至少需要 12 位。请记住这个密码，后续启动时需要输入。

![首次启动时设置密码](images/first-start.png)

密码设置完成后，程序会提示安装证书。此时出现证书尚未受信任的错误并退出，是首次配置过程中的预期提示。

![提示安装证书](images/certificate-required.png)

## 2. 安装证书

证书位于当前 Windows 用户目录下：

```text
%USERPROFILE%\.sheepsolver\proxy-ca.cer
```

在文件资源管理器的地址栏输入上面的路径并回车，打开证书文件，然后点击 **安装证书**。

![打开证书](images/certificate.png)

在证书导入向导中：

1. 存储位置选择 **本地计算机**，点击下一步，并按系统提示授权。

   ![选择本地计算机](images/certificate-location.png)

2. 选择 **将所有的证书都放入下列存储**，点击 **浏览**。

   ![选择证书存储](images/certificate-store.png)

3. 选择 **受信任的根证书颁发机构**，点击确定。

   ![选择受信任的根证书颁发机构](images/trusted-root.png)

4. 按照向导完成导入，直到提示 **导入成功**。

   ![证书导入成功](images/certificate-success.png)

## 3. 配置系统代理

打开 Windows **设置 → 网络和 Internet → 代理 → 手动设置代理**，开启代理服务器并填写：

| 配置项 | 内容 |
| --- | --- |
| 代理 IP 地址 | `127.0.0.1` |
| 端口 | `8899` |

点击 **保存**。

![配置系统代理](images/proxy-settings.png)

## 4. 重新启动并登录微信

再次运行程序：

```bash
java -jar sheep-solver.jar
```

输入首次设置的密码。看到 `sheep>` 提示符后，保持程序运行。

![程序启动成功](images/program-start.png)

**请重新登录微信**，然后打开羊了个羊并进入牌局。进入牌局后，终端出现 **已拿到牌局** 的提示，即表示程序已解析到牌局。

![成功获取牌局](images/board-captured.png)

## 5. 推理牌局

在终端输入以下命令并按回车：

```text
solve
```

等待求解完成，终端会输出逐步解题页面的 HTML 文件路径。

![求解并生成页面](images/solve-result.png)

## 6. 查看解题步骤

复制终端输出的 HTML 文件路径，粘贴到浏览器地址栏并打开。在页面上方选择关卡，即可查看对应关卡的牌面和解题步骤。

**第一关**

![第一关解题页面](images/guide-level-1.png)

**第二关**

![第二关解题页面](images/guide-level-2.png)

## 使用结束

在终端输入 `exit` 退出程序。使用完成后，请关闭手动代理，或恢复使用前的代理设置，否则程序退出后可能影响网络连接。

如不再使用本工具，可在 Windows 的本地计算机证书管理器中，找到 **受信任的根证书颁发机构**下的 `Sheep Solver Local Debug CA` 并移除该证书。请确认移除的是本工具生成的证书。

## 说明

本项目仅供学习与交流使用。
