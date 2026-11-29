package com.onetoall.auth.dto;

import com.onetoall.user.entity.User;

public record UserVO(Long id, String account, String nickname, String avatarUrl, String role) {

    public static UserVO from(User user) {
        return new UserVO(user.getId(), user.getAccount(), user.getNickname(),
                user.getAvatarUrl(), user.getRole());
    }
}
