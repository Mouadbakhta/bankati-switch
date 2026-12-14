package com.bankati.user.mapper;

import org.springframework.stereotype.Component;

import com.bankati.user.domain.User;
import com.bankati.user.dto.UserResponse;

/**
 * Conversion entité vers DTO. Les entités JPA ne sortent jamais des services :
 * les contrôleurs ne manipulent que des DTO.
 */
@Component
public class UserMapper {

    public UserResponse toResponse(User user) {
        return new UserResponse(
                user.getId(),
                user.getPhoneNumber(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.isMustChangePassword(),
                user.getCreatedAt());
    }
}
