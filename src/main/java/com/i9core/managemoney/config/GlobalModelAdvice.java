package com.i9core.managemoney.config;

import com.i9core.managemoney.model.User;
import com.i9core.managemoney.service.NotificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class GlobalModelAdvice {

    private final NotificationService notificationService;

    public GlobalModelAdvice(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @ModelAttribute
    public void addCommon(HttpServletRequest request, Model model) {
        Object attr = request.getAttribute(SessionKeys.CURRENT_USER);
        if (attr instanceof User user) {
            model.addAttribute("me", user);
            model.addAttribute("unreadCount", notificationService.unreadCount(user));
        }
        model.addAttribute("currentPath", request.getRequestURI());
    }
}
