package com.smarttravel.services.impl;

import com.smarttravel.dto.request.ItineraryCreateRequest;
import com.smarttravel.dto.response.ItineraryItemDto;
import com.smarttravel.dto.response.ItineraryResponse;
import com.smarttravel.entities.Destination;
import com.smarttravel.entities.Itinerary;
import com.smarttravel.entities.ItineraryDay;
import com.smarttravel.entities.ItineraryItem;
import com.smarttravel.entities.User;
import com.smarttravel.enums.ActivityCategory;
import com.smarttravel.enums.ItineraryVisibility;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.DestinationRepository;
import com.smarttravel.repositories.ItineraryDayRepository;
import com.smarttravel.repositories.ItineraryItemRepository;
import com.smarttravel.repositories.ItineraryRepository;
import com.smarttravel.repositories.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItineraryAndDestinationServiceTest {

    @Mock private ItineraryRepository itineraryRepository;
    @Mock private UserRepository userRepository;
    @Mock private ItineraryDayRepository itineraryDayRepository;
    @Mock private ItineraryItemRepository itineraryItemRepository;
    @Mock private DestinationRepository destinationRepository;

    private ItineraryServiceImpl itineraryService;
    private DestinationServiceImpl destinationService;
    private User user;

    @BeforeEach
    void setUp() {
        itineraryService = new ItineraryServiceImpl(
                itineraryRepository, userRepository, itineraryDayRepository, itineraryItemRepository);
        destinationService = new DestinationServiceImpl(destinationRepository);

        user = User.builder()
                .email("planner@smarttravel.test")
                .fullName("Tran Lich Trinh")
                .build();
        user.setId(4L);
    }

    @Test
    void itineraryCreateGeneratesDaysAndShareTokenAndHandlesReversedDates() {
        when(userRepository.findByEmail("planner@smarttravel.test")).thenReturn(Optional.of(user));
        when(itineraryRepository.save(any(Itinerary.class))).thenAnswer(inv -> {
            Itinerary it = inv.getArgument(0);
            if (it.getId() == null) {
                it.setId(100L);
            }
            return it;
        });
        when(itineraryDayRepository.save(any(ItineraryDay.class))).thenAnswer(inv -> inv.getArgument(0));

        ItineraryCreateRequest req = new ItineraryCreateRequest(
                "Kham pha Da Lat 3N2D",
                "Lich trinh tu tuc",
                LocalDate.of(2026, 12, 20),
                LocalDate.of(2026, 12, 22),
                new BigDecimal("5000000"),
                ItineraryVisibility.PUBLIC
        );

        ItineraryResponse res = itineraryService.createItinerary(req, "planner@smarttravel.test");
        assertEquals(3, res.getDays().size());
        assertTrue(res.getShareToken().startsWith("TRIP-"));
        assertEquals("Ngày 1", res.getDays().get(0).getTitle());
        assertEquals("Ngày 3", res.getDays().get(2).getTitle());

        // Reversed end date before start date defaults to 1 day
        ItineraryCreateRequest reversed = new ItineraryCreateRequest(
                "Chuyen di 1 ngay", "Test",
                LocalDate.of(2026, 12, 25),
                LocalDate.of(2026, 12, 20),
                BigDecimal.ZERO,
                ItineraryVisibility.PRIVATE
        );
        ItineraryResponse singleDay = itineraryService.createItinerary(reversed, "planner@smarttravel.test");
        assertEquals(1, singleDay.getDays().size());

        when(userRepository.findByEmail("missing@smarttravel.test")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class,
                () -> itineraryService.createItinerary(req, "missing@smarttravel.test"));
    }

    @Test
    void itineraryItemsCrudReorderShareTokenAndCostAggregation() {
        ItineraryItem existingItem = ItineraryItem.builder()
                .activityName("Tham quan Ho Xuan Huong")
                .startTime(LocalTime.of(8, 30))
                .endTime(LocalTime.of(10, 0))
                .estimatedCost(new BigDecimal("250000"))
                .category(ActivityCategory.ATTRACTION)
                .latitude(11.9404)
                .longitude(108.4583)
                .sortOrder(1)
                .build();
        existingItem.setId(501L);

        ItineraryDay day1 = ItineraryDay.builder()
                .dayNumber(1)
                .title("Ngày 1")
                .items(new ArrayList<>(List.of(existingItem)))
                .build();
        day1.setId(201L);

        Itinerary itinerary = Itinerary.builder()
                .user(user)
                .title("Da Lat Trip")
                .visibility(ItineraryVisibility.SHARED)
                .shareToken(null)
                .days(List.of(day1))
                .build();
        itinerary.setId(100L);

        when(userRepository.findByEmail("planner@smarttravel.test")).thenReturn(Optional.of(user));
        when(itineraryRepository.findByUserId(4L)).thenReturn(List.of(itinerary));
        when(itineraryRepository.findById(100L)).thenReturn(Optional.of(itinerary));
        when(itineraryDayRepository.findById(201L)).thenReturn(Optional.of(day1));
        when(itineraryItemRepository.save(any(ItineraryItem.class))).thenAnswer(inv -> inv.getArgument(0));
        when(itineraryRepository.save(any(Itinerary.class))).thenAnswer(inv -> inv.getArgument(0));

        // My itineraries & cost sum
        List<ItineraryResponse> myTrips = itineraryService.getMyItineraries("planner@smarttravel.test");
        assertEquals(1, myTrips.size());
        assertEquals(new BigDecimal("250000"), myTrips.get(0).getTotalCost());

        // Add item with valid & invalid time format handled gracefully
        ItineraryItemDto newItem = ItineraryItemDto.builder()
                .activityName("An trua banh can")
                .startTime("12:00")
                .endTime("invalid-time")
                .estimatedCost(new BigDecimal("150000"))
                .category(ActivityCategory.RESTAURANT)
                .build();
        ItineraryResponse afterAdd = itineraryService.addItem(100L, 201L, newItem, "planner@smarttravel.test");
        assertNotNull(afterAdd);
        verify(itineraryItemRepository).save(any(ItineraryItem.class));

        // Reorder items
        when(itineraryItemRepository.findById(501L)).thenReturn(Optional.of(existingItem));
        when(itineraryItemRepository.findById(999L)).thenReturn(Optional.empty());
        itineraryService.reorderItems(100L, 201L, List.of(999L, 501L), "planner@smarttravel.test");
        assertEquals(2, existingItem.getSortOrder());

        // Delete item
        itineraryService.deleteItem(100L, 501L, "planner@smarttravel.test");
        verify(itineraryItemRepository).deleteById(501L);

        // Generate shareToken when null, then reuse existing
        String token = itineraryService.generateShareToken(100L, "planner@smarttravel.test");
        assertTrue(token.startsWith("TRIP-"));
        assertEquals(token, itineraryService.generateShareToken(100L, "planner@smarttravel.test"));

        // Lookup by shareToken & missing token
        when(itineraryRepository.findByShareToken(token)).thenReturn(Optional.of(itinerary));
        assertEquals("Da Lat Trip", itineraryService.getItineraryByShareToken(token).getTitle());

        when(itineraryRepository.findByShareToken("TRIP-NONE")).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> itineraryService.getItineraryByShareToken("TRIP-NONE"));
    }

    @Test
    void destinationCrudAndDuplicateNameValidation() {
        Destination daNang = Destination.builder()
                .name("Đà Nẵng")
                .city("Đà Nẵng")
                .country("Việt Nam")
                .description("Thành phố đáng sống")
                .latitude(16.0544)
                .longitude(108.2022)
                .build();
        daNang.setId(1L);

        when(destinationRepository.findAll()).thenReturn(List.of(daNang));
        when(destinationRepository.findById(1L)).thenReturn(Optional.of(daNang));
        when(destinationRepository.findById(99L)).thenReturn(Optional.empty());
        when(destinationRepository.existsByNameIgnoreCase("Đà Nẵng")).thenReturn(false);
        when(destinationRepository.save(any(Destination.class))).thenAnswer(inv -> inv.getArgument(0));

        assertEquals(1, destinationService.getAllDestinations().size());
        assertEquals("Đà Nẵng", destinationService.getDestinationById(1L).getName());
        assertThrows(ResourceNotFoundException.class, () -> destinationService.getDestinationById(99L));

        Destination created = destinationService.createDestination(daNang);
        assertEquals("Đà Nẵng", created.getName());

        // Duplicate name rejected
        when(destinationRepository.existsByNameIgnoreCase("Đà Nẵng")).thenReturn(true);
        assertThrows(BadRequestException.class, () -> destinationService.createDestination(daNang));

        // Update and delete
        Destination patch = Destination.builder()
                .name("Đà Nẵng Mới")
                .city("Đà Nẵng")
                .country("Việt Nam")
                .description("Cập nhật")
                .imageUrl("https://cdn.test/dn.jpg")
                .latitude(16.06)
                .longitude(108.21)
                .build();
        Destination updated = destinationService.updateDestination(1L, patch);
        assertEquals("Đà Nẵng Mới", updated.getName());

        destinationService.deleteDestination(1L);
        verify(destinationRepository).delete(daNang);
    }
}
