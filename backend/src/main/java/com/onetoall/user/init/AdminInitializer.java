package com.onetoall.user.init;

import com.onetoall.auth.service.AuthService;
import com.onetoall.common.exception.BusinessException;
import com.onetoall.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class AdminInitializer implements ApplicationRunner {

    private final AppProperties properties;
    private final AuthService authService;

    @Override
    public void run(ApplicationArguments args) {
        String account = properties.admin().account();
        String password = properties.admin().password();
        if (!StringUtils.hasText(account) || !StringUtils.hasText(password)) {
            log.warn("未配置初始管理员账号，跳过创建（设置 ONETOALL_ADMIN_ACCOUNT / ONETOALL_ADMIN_PASSWORD）");
            return;
        }
        try {
            authService.createAccount(account, password, "管理员", "admin");
            log.info("已创建初始管理员账号：{}", account);
        } catch (BusinessException ex) {
            if (!"ACCOUNT_EXISTS".equals(ex.getCode())) {
                throw ex;
            }
        }
    }
}
