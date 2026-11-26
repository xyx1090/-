# Dental Cloud 阿里云发布

网站地址 `https://myxueyuxiang.cn/`。网页和患者小程序共用阿里云 Windows Server 上的 Dental API 与 PostgreSQL。发布包内含与本机运行版本相同的 JAR、患者小程序源码、文件 SHA256 清单以及现有服务升级脚本。

后续调试沿用同一套源码与发布流程。完成本机验证后，按同一构建生成云端包并校验 JAR SHA256。云端部署完成后，再在域名上复验本次变更的功能。

## 使用 Workbench 更新现有 IIS 与 DentalApi

1. 从阿里云控制台进入目标 ECS 的 Workbench。用有权管理 DentalApi、读取既有数据库凭据的 Windows 账号连接。通过 Workbench 重定向驱动器上传全栈发布 ZIP，再解压到独立目录，例如 `C:\DentalRelease`。参阅[阿里云 Workbench 文件上传](https://help.aliyun.com/en/ecs/user-guide/manage-files)。
2. 在服务器管理员 PowerShell 运行以下命令。脚本通过服务路径定位现有安装，备份数据库和 JAR，验证迁移并补入虚构课程数据，再切换服务。输入的两个演示密码分别用于示例员工与示例患者的首次绑定。发布包保留数据库中的现有账号与业务记录。

```powershell
Set-Location C:\DentalRelease
.\deploy\windows\service\Update-StageDemo.ps1
```

存在多位有效连锁管理员时，通过 `-AdminUserId` 指定一个已确认的现任管理员用户编号。实例安装路径特殊时可以传入 `-InstallRoot`。如果命令提示尚未安装服务或尚无管理员，参阅发布包内的 `DEPLOYMENT.md`。重复运行会补齐号源并复用已写入的历史样例。

3. 脚本会输出公网健康状态、门店总数、发布版本及 JAR SHA256。将 SHA256 与包内 `release-manifest.json` 和本机 `backend/target/dental-api.jar` 的摘要核对。它还会请求公网新网页资源并与 JAR 内相同资源做字节比对。
4. 从包内 `patient-miniprogram` 导入微信开发者工具，沿用 AppID `wx9cb1aabadfea9642`。在微信公众平台维护 request 合法域名 `https://myxueyuxiang.cn`，保持真机域名和证书校验开启。由该小程序的开发成员使用「预览」或上传为体验版。
5. 在真机用示例患者账号或微信登录，提交一笔样例预约。使用指定医生的云端示例账号登录同域名网页，在接诊管理刷新并核对详情。云端示例角色账号见包内 `web-guide.md`，连锁管理员使用服务器已有账号。
6. 用示例医生提交一笔物料申请，分别登录甲、乙两店经理账号，核对各自门店的治疗方案清单和物料审批单据。由申请所属门店的经理审核，再回到医生工作台确认结果。
7. 缴费前记录门店经理和连锁管理员工作台中的「今日营业额」和「小程序演示缴费」。患者缴纳挂号费后，在付款日刷新并核对营业额增加相应金额、演示缴费增加一笔。选择另一门店可复核门店归属。患者端核对挂号费变成「已缴费」并开具报销单。医生发布带金额的治疗方案后，检查患者「我的账单」和「消息中心」的新记录。

域名和 TLS 配置见[微信小程序网络文档](https://developers.weixin.qq.com/miniprogram/dev/framework/ability/network.html)和[微软 IIS 反向代理说明](https://learn.microsoft.com/en-us/iis/extensions/url-rewrite-module/reverse-proxy-with-url-rewrite-v2-and-application-request-routing)。
