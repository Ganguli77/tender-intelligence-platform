package com.tender.backend.configs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tender.backend.model.User;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DataInitializerTest {

    @Test
    void existingAdminWithEmailAndNoStoredUsernameIsBackfilled() {
        UserRepository userRepository = mock(UserRepository.class);
        TenderRepository tenderRepository = mock(TenderRepository.class);
        User admin = new User();
        admin.setId(1L);
        admin.setEmail("admin@nextender.ai");
        admin.setRole("ADMIN");

        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("admin@nextender.ai")).thenReturn(Optional.of(admin));
        when(userRepository.findByUsernameIgnoreCase("admin@nextender.ai")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(tenderRepository.findAll()).thenReturn(List.of());
        when(tenderRepository.count()).thenReturn(0L);

        new DataInitializer(tenderRepository, userRepository, true).run();

        assertEquals("admin", admin.getUsername());
        verify(userRepository).save(admin);
    }

    @Test
    void repeatedRunsSeedOneAdminUsingUniqueIdentifiers() {
        UserRepository userRepository = mock(UserRepository.class);
        TenderRepository tenderRepository = mock(TenderRepository.class);
        List<User> users = new ArrayList<>();

        when(userRepository.findByUsernameIgnoreCase("admin")).thenAnswer(invocation ->
                users.stream()
                        .filter(user -> user.getUsername() != null
                                && user.getUsername().equalsIgnoreCase("admin"))
                        .findFirst()
        );
        when(userRepository.findByEmailIgnoreCase("admin@nextender.ai")).thenAnswer(invocation ->
                users.stream()
                        .filter(user -> user.getEmail() != null
                                && user.getEmail().equalsIgnoreCase("admin@nextender.ai"))
                        .findFirst()
        );
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            if (user.getId() == null) {
                user.setId(1L);
            }
            if (!users.contains(user)) {
                users.add(user);
            }
            return user;
        });
        when(tenderRepository.findAll()).thenReturn(List.of());
        when(tenderRepository.count()).thenReturn(0L);

        DataInitializer initializer = new DataInitializer(tenderRepository, userRepository, true);
        initializer.run();
        initializer.run();

        assertEquals(1, users.size());
        assertEquals("admin", users.get(0).getUsername());
        assertEquals("admin@nextender.ai", users.get(0).getEmail());
        assertEquals("ADMIN", users.get(0).getRole());
        verify(userRepository, times(1)).save(any(User.class));
    }
}
