package com.tender.backend.configs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.tender.backend.model.Tender;
import com.tender.backend.model.User;
import com.tender.backend.repository.TenderRepository;
import com.tender.backend.repository.UserRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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

    @Test
    void seedsTenActiveOfficialGeMTendersWithFutureDeadlines() {
        UserRepository userRepository = mock(UserRepository.class);
        TenderRepository tenderRepository = mock(TenderRepository.class);
        List<Tender> savedTenders = new ArrayList<>();

        when(userRepository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("admin@nextender.ai")).thenReturn(Optional.empty());
        when(tenderRepository.findAll()).thenReturn(List.of());
        when(tenderRepository.count()).thenReturn(0L);
        when(tenderRepository.saveAll(any())).thenAnswer(invocation -> {
            Iterable<Tender> seeds = invocation.getArgument(0);
            List<Tender> saved = new ArrayList<>();
            seeds.forEach(saved::add);
            savedTenders.addAll(saved);
            return saved;
        });

        new DataInitializer(tenderRepository, userRepository, true).run();

        Set<String> expectedReferences = Set.of(
                "GEM/2026/B/7826410",
                "GEM/2026/B/7245876",
                "GEM/2026/B/7245643",
                "GEM/2026/B/8066451",
                "GEM/2026/B/8048284",
                "GEM/2026/B/8052677",
                "GEM/2026/B/7978192",
                "GEM/2026/B/8027449",
                "GEM/2026/B/7848413",
                "GEM/2025/B/6698578"
        );
        List<Tender> geMTenders = savedTenders.stream()
                .filter(tender -> tender.getReferenceNo().startsWith("GEM/"))
                .toList();

        assertEquals(expectedReferences, geMTenders.stream()
                .map(Tender::getReferenceNo)
                .collect(Collectors.toSet()));
        assertTrue(geMTenders.stream().allMatch(tender -> "Open".equals(tender.getStatus())));
        assertTrue(geMTenders.stream()
                .allMatch(tender -> tender.getDeadline().isAfter(LocalDate.of(2026, 12, 7))));
        assertTrue(geMTenders.stream()
                .allMatch(tender -> tender.getOfficialUrl().startsWith("https://bidplus.gem.gov.in/")));
        assertTrue(geMTenders.stream().allMatch(tender -> tender.getAmountValue() == null));
    }
}
