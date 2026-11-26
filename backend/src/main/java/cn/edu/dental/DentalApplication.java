package cn.edu.dental;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class DentalApplication {
    public static void main(String[] args) {
        if (args.length == 1 && "migrate".equals(args[0])) {
            cn.edu.dental.shared.MigrationRunner.run(System.getenv());
            return;
        }
        if(args.length>0 && ("bootstrap-admin".equals(args[0]) || "seed-demo".equals(args[0]) || "seed-stage-demo".equals(args[0]) || "load-sessions".equals(args[0]) || "web-account".equals(args[0]))) {
            var application=new SpringApplication(DentalApplication.class);
            application.setWebApplicationType(org.springframework.boot.WebApplicationType.NONE);
            try(var context=application.run()) {
                if("web-account".equals(args[0])) {
                    context.getBean(cn.edu.dental.identity.WebAccountCommand.class).run(args);
                } else if("bootstrap-admin".equals(args[0])) {
                    if(args.length!=3)throw new IllegalArgumentException("需要用户编号和重复核对编号");
                    context.getBean(cn.edu.dental.identity.AdminBootstrap.class).initialize(java.util.UUID.fromString(args[1]),java.util.UUID.fromString(args[2]));
                    System.out.println("首管理员初始化成功。");
                } else if("load-sessions".equals(args[0])) {
                    if(args.length!=1)throw new IllegalArgumentException("负载会话命令不接受其他参数");
                    var data=context.getBean(cn.edu.dental.shared.LoadSessionRunner.class).prepare();
                    System.out.println("DENTAL_LOAD_SESSIONS="+context.getBean(tools.jackson.databind.ObjectMapper.class).writeValueAsString(data));
                } else if ("seed-stage-demo".equals(args[0])) {
                    if (args.length != 2) throw new IllegalArgumentException("需要一位现有连锁管理员的用户编号");
                    var users = context.getBean(cn.edu.dental.shared.DemoSeedRunner.class).seedStage(
                        java.util.UUID.fromString(args[1]), System.getenv("DENTAL_SEED_STAFF_PASSWORD"), System.getenv("DENTAL_SEED_PATIENT_PASSWORD"));
                    System.out.println("虚构示例已就绪，共 " + (users.size() - 1) + " 个演示身份。");
                } else {
                    if(args.length!=2)throw new IllegalArgumentException("需要指定故事，例如 US1");
                    var users=context.getBean(cn.edu.dental.shared.DemoSeedRunner.class).seed(args[1]);
                    System.out.println("演示数据已就绪："+users.size()+" 个虚拟身份；管理员演示身份为 chain-admin。");
                }
            }
            return;
        }
        SpringApplication.run(DentalApplication.class, args);
    }
}
