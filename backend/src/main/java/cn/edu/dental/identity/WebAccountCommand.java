package cn.edu.dental.identity;

import java.io.Console;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class WebAccountCommand {
    private final WebAccounts accounts;

    public WebAccountCommand(WebAccounts accounts) {
        this.accounts = accounts;
    }

    public void run(String[] args) {
        Console console = System.console();
        if (console == null) throw new IllegalArgumentException("请在交互式终端中运行网页账号命令。");
        boolean bind = args.length == 4 && "bind".equals(args[1]);
        boolean reset = args.length == 3 && "reset".equals(args[1]);
        if (!bind && !reset) throw new IllegalArgumentException("用法：web-account bind 账号 用户编号 | reset 账号");
        char[] password = console.readPassword("输入密码（至少 12 个字符）：");
        char[] repeated = console.readPassword("再次输入密码：");
        try {
            if (password == null || !Arrays.equals(password, repeated))
                throw new IllegalArgumentException("两次输入的密码不一致。");
            if (bind) accounts.bind(args[2], UUID.fromString(args[3]), new String(password));
            else accounts.reset(args[2], new String(password));
            console.printf("网页账号已更新。%n");
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (repeated != null) Arrays.fill(repeated, '\0');
        }
    }
}
