# Windows Server部署与验收

已有完整云端服务时，按同包 `WEBSITE.md` 的 Workbench 步骤运行 `Update-StageDemo.ps1`，同时更新网页/API 和初始化课程示例。下文提供首次安装和手工维护步骤。

目标为 Windows Server 2022、2 核 2 GB，域名 `myxueyuxiang.cn`，原公网 IP 为 `47.99.3.198`。部署前在阿里云 ECS 核对公网 IP。以下命令在远程桌面的服务器管理员 PowerShell 中执行，配置 IIS 域名可参阅同包的 `WEBSITE.md`。

## 确定部署路径

```powershell
Get-Service -Name DentalApi -ErrorAction SilentlyContinue
Test-Path 'D:\Dental\private\application-stage.yml'
```

两项都存在，并且现有服务使用本包的 `D:\Dental` 路径和 `dental_stage` 数据库时，按下文「升级现有服务」。只部署过 IIS 静态网页时，按「首次安装」执行，再把 IIS 站点切换到反向代理目录。若服务器使用了其他路径或数据库名，先从服务配置核对实际值，避免把新包解压到现有目录。

## 首次安装

将部署ZIP解压到 `D:\Dental`，使 `D:\Dental\app\dental-api.jar` 直接存在。包内有JAR、WinSW 2.12.0 x64、服务XML、IIS规则、数据库初始化／迁移、备份恢复脚本和SHA256清单；没有开发电脑的私有凭据、AppSecret、数据备份或演示会话。服务器另安装已核对版本的JDK21到 `D:\Dental\jdk-21`，PostgreSQL18及IIS／URL Rewrite／ARR。在开发电脑构建，服务器无需Maven或IDE。

通过阿里云控制台远程连接或已授权的管理通道进入服务器。首次安装使用管理员PowerShell，逐项执行；不需要将服务器密码发到聊天。

```powershell
Set-Location D:\Dental
.\deploy\windows\postgres\Initialize-Stage.ps1
.\deploy\windows\postgres\Migrate-Stage.ps1
.\deploy\windows\service\Save-StageConfiguration.ps1
```

初始化脚本隐藏读取服务器本机PostgreSQL管理员密码，生成独立stage迁移／运行密码；只创建新资源，遇到未知同名库或缺失对应凭据会停止。迁移独立运行，不依赖微信密钥。配置脚本隐藏读取真实AppSecret，直接读取服务器的运行账号凭据生成私有YAML，不在终端打印秘密。开发电脑DPAPI文件不能跨电脑直接使用。

创建本机普通用户 `dental_svc`，通过Windows管理界面配置密码及“作为服务登录”。私有目录限制为Administrators、SYSTEM与该服务用户；服务用户只读配置和app目录，只可写logs。备份账号另按备份说明配置，不让运行服务持有数据库管理员或迁移密码。确认PostgreSQL只监听回环，stage运行账号不能创建／迁移表。

```powershell
.\deploy\windows\service\Install-Service.ps1
```

安装脚本先使用LocalService安装并保持停止状态；在“服务→DentalApi→属性→登录”改为 `本机名\dental_svc`，再运行：

```powershell
.\deploy\windows\service\Start-CheckedService.ps1
Invoke-RestMethod http://127.0.0.1:8080/api/v1/health
```

Stage启动强制真实微信配置及禁用模拟身份。没有AppSecret时停在准备／迁移阶段，不能填假密钥冒充真实联调。首位真实用户须先登录形成用户ID，再执行 `deploy\windows\service\Bootstrap-StageAdmin.ps1 -UserId <真实用户编号>`，在本机再次核对编号；仅允许首次初始化，不覆盖已有管理员。现有开发演示账号不迁入stage，`seed-demo Full`在stage会被拒绝。

## 升级现有服务

把新 ZIP 单独解压到 `D:\DentalRelease`。确认 `D:\DentalRelease\app\dental-api.jar`、`release-manifest.json` 和 `deploy` 位于该目录。保留线上 `D:\Dental\private`、IIS HTTPS 绑定和服务的运行账号。通过服务器上能解密原迁移凭据的 Windows 账号操作。

先校验新 JAR，并给数据库和现用 JAR 做备份。

```powershell
$release = 'D:\DentalRelease'
$current = 'D:\Dental'
$backup = Join-Path "$current\backups" ("before-web-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))
$manifest = Get-Content -LiteralPath "$release\release-manifest.json" -Raw | ConvertFrom-Json
$newJar = "$release\app\dental-api.jar"
if ((Get-FileHash -LiteralPath $newJar -Algorithm SHA256).Hash -ne $manifest.jarSha256) {
    throw '新 JAR 校验失败，请重新传输部署包。'
}
& {
    $ErrorActionPreference = 'Stop'
    New-Item -ItemType Directory -Path $backup | Out-Null
    & "$release\deploy\windows\backup\Backup-Database.ps1" -Environment Stage -CredentialDirectory "$current\private" -OutputDirectory "$backup\db"
    Copy-Item -LiteralPath "$current\app\dental-api.jar" -Destination "$backup\dental-api.jar"
}
```

备份成功后再执行下一段。迁移脚本会使用已替换的 JAR 和服务器原有迁移凭据。迁移报错时，先查看日志，暂停启动新版本。

```powershell
& {
    $ErrorActionPreference = 'Stop'
    if (!(Test-Path -LiteralPath "$backup\dental-api.jar") -or
        !(Get-ChildItem -LiteralPath "$backup\db" -Filter '*.manifest.json' -File)) {
        throw '请完成上一段备份再继续。'
    }
    Stop-Service -Name DentalApi
    (Get-Service -Name DentalApi).WaitForStatus('Stopped', [TimeSpan]::FromSeconds(40))
    Copy-Item -LiteralPath $newJar -Destination "$current\app\dental-api.jar" -Force
    & "$release\deploy\windows\postgres\Migrate-Stage.ps1" -InstallRoot $current
    Start-Service -Name DentalApi
}
```

等待服务启动，再检查回环和 HTTPS。

```powershell
curl.exe -fsS http://127.0.0.1:8080/api/v1/health
curl.exe -fsS https://myxueyuxiang.cn/api/v1/health
```

若回环返回 `{"status":"UP"}` 而域名报错，检查 IIS 的站点物理目录、HTTPS 绑定及 ARR 代理。若回环也失败，先查本页末尾所列日志。备份目录中的旧 JAR 可供排查或经数据库兼容性核对后恢复。

## HTTPS和验收记录

备案与域名条件满足后，配置 A 记录、证书、IIS HTTPS 443 及 ARR 代理；IIS 站点只放 `deploy\windows\iis\web.config`，不放 JAR 或私有目录。此规则同时转发网站首页、资源与业务接口。参考[微软官方反向代理说明](https://learn.microsoft.com/en-us/iis/extensions/url-rewrite-module/reverse-proxy-with-url-rewrite-v2-and-application-request-routing)。安全组及系统防火墙不向公网暴露 8080／5432，管理入口按实际管理来源限制。只有仍计划使用小程序时才更新小程序 apiBase 和 request 合法域名。

| 云端检查 | 实际结果 |
|---|---|
| ZIP文件清单及JAR SHA256一致 | 待服务器核验 |
| stage 初始化、迁移至 V016、独立运行权限 | 待服务器核验 |
| 受限服务账号启动、回环健康UP、模拟身份禁用 | 未验证 |
| 域名／完整证书链／HTTPS接口及端口限制 | 未验证 |
| 退出远程桌面后仍可访问 | 未验证 |
| 关闭开发电脑后手机仍可访问 | 未验证 |
| 服务器重启后服务自动恢复及数据仍在 | 未验证 |
| 2GB实际JVM／PG／IIS／系统内存与换页、20用户性能 | 未验证 |
| 02:00每日备份、外部副本、24hRPO和2hRTO | 未验证 |

日志：`D:\Dental\logs\application\dental-api.log` 和 `D:\Dental\logs\wrapper`。应用单文件10MB、7天、总100MB；wrapper按XML轮换。失败先保留日志和请求编号，再修复重试。升级前备份、停止服务、保留上一JAR和清单，独立迁移成功后替换并启服务；数据库只前向迁移，不把旧JAR自动回退当作数据库可逆。

WinSW来源和配置以[官方2.12.0发行页](https://github.com/winsw/winsw/releases/tag/v2.12.0)及[该版本配置文档](https://github.com/winsw/winsw/blob/v2.12.0/doc/xmlConfigFile.md)为依据。包内本地摘要用于传输一致性核验，没有宣称存在未核实的官方SHA256签名。
