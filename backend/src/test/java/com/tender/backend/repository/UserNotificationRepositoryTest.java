package com.tender.backend.repository;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tender.backend.controller.NotificationController;
import com.tender.backend.model.UserNotification;
import java.security.Principal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

@DataJpaTest
class UserNotificationRepositoryTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private UserNotificationRepository notifications;

    @Test
    void newNotificationWithoutReadStatusPersistsAsUnread() {
        UserNotification notification = new UserNotification();
        notification.setRecipientEmail("supplier@example.com");
        notification.setTitle("Bid permission requested");
        notification.setMessage("A tender needs your review.");

        UserNotification saved = notifications.saveAndFlush(notification);
        entityManager.clear();

        UserNotification reloaded = notifications.findById(saved.getId()).orElseThrow();
        assertFalse(reloaded.isRead());
    }

    @Test
    void authenticatedEmailCanRetrieveRequestApprovalAndRejectionNotifications() {
        String email = "viraj@example.com";
        notifications.saveAllAndFlush(List.of(
                notification(email, "Bid permission request submitted"),
                notification(email, "Bid permission approved"),
                notification(email, "Bid permission rejected")
        ));
        NotificationController controller = new NotificationController(notifications);
        Principal authenticatedUser = () -> email;

        List<UserNotification> result = controller.getNotifications(authenticatedUser);

        assertEquals(3, result.size());
        assertTrue(result.stream().allMatch(item -> email.equals(item.getRecipientEmail())));
        assertTrue(result.stream().anyMatch(item -> "Bid permission request submitted".equals(item.getTitle())));
        assertTrue(result.stream().anyMatch(item -> "Bid permission approved".equals(item.getTitle())));
        assertTrue(result.stream().anyMatch(item -> "Bid permission rejected".equals(item.getTitle())));
        assertTrue(notifications.findByRecipientEmailOrderByCreatedAtDesc("viraj").isEmpty());
    }

    private UserNotification notification(String recipientEmail, String title) {
        UserNotification notification = new UserNotification();
        notification.setRecipientEmail(recipientEmail);
        notification.setTitle(title);
        notification.setMessage("Request-to-Bid notification.");
        return notification;
    }
}
