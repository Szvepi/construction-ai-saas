package com.buildassist.service;

import com.buildassist.model.TradeProfile;
import com.buildassist.model.User;
import com.buildassist.repository.CatalogItemRepository;
import com.buildassist.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CatalogServiceTradeProfileTest {

    @Mock
    private CatalogItemRepository catalogItemRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CatalogItemValidator catalogItemValidator;
    @Mock
    private ObjectMapper objectMapper;

    @Test
    void savesARecognizedPresetOnTheCurrentUser() {
        User user = new User();
        user.setId(42L);
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        CatalogService service = new CatalogService(
                catalogItemRepository, userRepository, catalogItemValidator, objectMapper);

        service.setTradeProfile(42L, "painting");

        assertEquals(TradeProfile.PAINTING, user.getPrimaryTradeProfile());
        verify(userRepository).save(user);
    }

    @Test
    void rejectsUnknownPresetIds() {
        User user = new User();
        user.setId(42L);
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        CatalogService service = new CatalogService(
                catalogItemRepository, userRepository, catalogItemValidator, objectMapper);

        assertThrows(IllegalArgumentException.class, () -> service.setTradeProfile(42L, "unknown"));
    }
}
