package com.tender.backend.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.tender.backend.model.User;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class UserRepositoryIdentifierTest {

    @Test
    void identifierDoesNotSelectAnArbitraryUserWhenDisplayNameIsNotUnique() {
        UserRepository repository = mock(UserRepository.class);
        doCallRealMethod().when(repository).findByIdentifier("admin");
        when(repository.findByEmailIgnoreCase("admin")).thenReturn(Optional.empty());
        when(repository.findByUsernameIgnoreCase("admin")).thenReturn(Optional.empty());
        when(repository.findAllByNameIgnoreCase("admin")).thenReturn(List.of(new User(), new User()));

        assertFalse(repository.findByIdentifier("admin").isPresent());
    }

    @Test
    void identifierStillSupportsAUniqueDisplayName() {
        User expected = new User();
        UserRepository repository = mock(UserRepository.class);
        doCallRealMethod().when(repository).findByIdentifier("unique name");
        when(repository.findByEmailIgnoreCase("unique name")).thenReturn(Optional.empty());
        when(repository.findByUsernameIgnoreCase("unique name")).thenReturn(Optional.empty());
        when(repository.findAllByNameIgnoreCase("unique name")).thenReturn(List.of(expected));

        assertEquals(Optional.of(expected), repository.findByIdentifier("unique name"));
    }
}
