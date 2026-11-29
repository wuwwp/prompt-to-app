package com.onetoall.user.init;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.onetoall.config.AppProperties;
import com.onetoall.user.entity.User;
import com.onetoall.user.mapper.UserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private final AppProperties properties;
    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;

    @Override
    public void run(ApplicationArguments args) {
        String account = properties.admin().account();
        String password = properties.admin().password();
        if (!StringUtils.hasText(account) || !StringUtils.hasText(password)) {
            log.warn("未配置初始管理员账号，跳过创建（设置 ONETOALL_ADMIN_ACCOUNT / ONETOALL_ADMIN_PASSWORD）");
            return;
        }
        User exists = userMapper.selectOne(
                Wrappers.<User>lambdaQuery().eq(User::getAccount, account));
        if (exists != null) {
            return;
        }
        User admin = new User();
        admin.setAccount(account);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setNickname("管理员");
        admin.setAvatarUrl("");
        admin.setRole("admin");
        admin.setStatus(0);
        userMapper.insert(admin);
        log.info("已创建初始管理员账号：{}", account);
    }
}
