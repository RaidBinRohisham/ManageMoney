package com.i9core.managemoney.service;

import com.i9core.managemoney.model.Notification;
import com.i9core.managemoney.model.Role;
import com.i9core.managemoney.model.User;
import com.i9core.managemoney.repository.NotificationRepository;
import com.i9core.managemoney.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;

    public NotificationService(NotificationRepository notificationRepository, UserRepository userRepository) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
    }

    public void notify(User user, String title, String message) {
        Notification n = new Notification();
        n.setUser(user);
        n.setTitle(title);
        n.setMessage(message);
        n.setReadFlag(false);
        n.setCreatedAt(LocalDateTime.now());
        notificationRepository.save(n);
    }

    public void notifyRole(Role role, String title, String message) {
        for (User u : userRepository.findByRole(role)) {
            notify(u, title, message);
        }
    }

    public List<Notification> forUser(User user) {
        return notificationRepository.findByUserOrderByCreatedAtDesc(user);
    }

    public long unreadCount(User user) {
        return notificationRepository.countByUserAndReadFlagFalse(user);
    }

    @Transactional
    public void markRead(User user, Long id) {
        notificationRepository.findById(id)
                .filter(n -> n.getUser().getId().equals(user.getId()))
                .ifPresent(n -> n.setReadFlag(true));
    }

    @Transactional
    public void markAllRead(User user) {
        notificationRepository.findByUserOrderByCreatedAtDesc(user).forEach(n -> n.setReadFlag(true));
    }
}
