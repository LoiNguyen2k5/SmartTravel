package com.smarttravel.services.impl;

import com.smarttravel.dto.request.TourCreateRequest;
import com.smarttravel.dto.response.TourResponse;
import com.smarttravel.entities.Destination;
import com.smarttravel.entities.Review;
import com.smarttravel.entities.Role;
import com.smarttravel.entities.Tour;
import com.smarttravel.entities.User;
import com.smarttravel.entities.VisaTemplate;
import com.smarttravel.enums.RoleEnum;
import com.smarttravel.enums.TourCategory;
import com.smarttravel.enums.TourStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.DestinationRepository;
import com.smarttravel.repositories.TourRepository;
import com.smarttravel.repositories.UserRepository;
import com.smarttravel.repositories.VisaRequirementRepository;
import com.smarttravel.repositories.VisaTemplateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TourServiceSearchAndCrudTest {

    @Mock private TourRepository tourRepository;
    @Mock private UserRepository userRepository;
    @Mock private DestinationRepository destinationRepository;
    @Mock private VisaTemplateRepository visaTemplateRepository;
    @Mock private VisaRequirementRepository visaRequirementRepository;

    private TourServiceImpl tourService;
    private User vendorA;
    private User vendorB;
    private User admin;

    @BeforeEach
    void setUp() {
        tourService = new TourServiceImpl(
                tourRepository, userRepository, destinationRepository, visaTemplateRepository, visaRequirementRepository);

        Role vendorRole = new Role(2L, RoleEnum.ROLE_VENDOR);
        Role adminRole = new Role(3L, RoleEnum.ROLE_ADMIN);

        vendorA = User.builder().email("vendorA@smarttravel.test").fullName("Vendor A").roles(Set.of(vendorRole)).build();
        vendorA.setId(10L);
        vendorB = User.builder().email("vendorB@smarttravel.test").fullName("Vendor B").roles(Set.of(vendorRole)).build();
        vendorB.setId(11L);
        admin = User.builder().email("admin@smarttravel.test").fullName("Admin").roles(Set.of(adminRole)).build();
        admin.setId(12L);
    }

    @Test
    void searchToursAndTransportMetadataInferenceAcrossCategories() {
        Destination japanDest = Destination.builder().name("Tokyo").country("Nhật Bản").build();
        japanDest.setId(1L);
        VisaTemplate japanVisa = VisaTemplate.builder()
                .country("Nhật Bản")
                .visaFee(new BigDecimal("1500000"))
                .consularFee(new BigDecimal("650000"))
                .processingDays(8)
                .bufferDays(4)
                .build();
        japanVisa.setId(5L);

        Tour jpTour = Tour.builder()
                .title("Tour Nhật Bản Tokyo 5N4Đ")
                .price(new BigDecimal("28900000"))
                .durationDays(5)
                .durationNights(4)
                .departureLocation("TP. Hồ Chí Minh")
                .category(TourCategory.NUOC_NGOAI)
                .status(TourStatus.ACTIVE)
                .destination(japanDest)
                .visaTemplate(japanVisa)
                .galleryUrls("https://img.test/1.jpg\nhttps://img.test/2.jpg")
                .reviews(List.of(Review.builder().rating(5).build(), Review.builder().rating(4).build()))
                .vendor(vendorA)
                .build();
        jpTour.setId(101L);

        Tour dalatTour = Tour.builder()
                .title("Tour Đà Lạt 3N2Đ")
                .price(new BigDecimal("3500000"))
                .durationDays(3)
                .durationNights(2)
                .departureLocation("TP. Hồ Chí Minh")
                .category(TourCategory.DOMESTIC)
                .status(TourStatus.ACTIVE)
                .vendor(vendorA)
                .build();
        dalatTour.setId(102L);

        when(tourRepository.findByStatus(TourStatus.ACTIVE)).thenReturn(List.of(jpTour, dalatTour));
        when(visaRequirementRepository.findTourIdsWithCustomRequirements(List.of(101L, 102L))).thenReturn(Set.of());

        List<TourResponse> active = tourService.getAllActiveTours();
        assertEquals(2, active.size());
        assertEquals("FLIGHT", active.get(0).getTransportMode());
        assertEquals("SGN", active.get(0).getFromTerminalCode());
        assertEquals("NRT", active.get(0).getToTerminalCode());
        assertEquals(4.5, active.get(0).getAverageRating());
        assertEquals(2, active.get(0).getGallery().size());
        assertTrue(active.get(0).getRequiresVisa());

        assertEquals("LAND_SEA", active.get(1).getTransportMode());
        assertEquals("HCM", active.get(1).getFromTerminalCode());
        assertEquals("DLI", active.get(1).getToTerminalCode());
        assertFalse(active.get(1).getRequiresVisa());

        // Search filters: 1_DAY, 1_TO_3_DAYS, OVER_3_DAYS
        when(tourRepository.searchTours("TP.HCM", "Đà Lạt", TourCategory.DOMESTIC, BigDecimal.ZERO, new BigDecimal("5000000"), 1, 3))
                .thenReturn(List.of(dalatTour));
        when(visaRequirementRepository.findTourIdsWithCustomRequirements(List.of(102L))).thenReturn(Set.of());
        List<TourResponse> filtered = tourService.searchTours(
                "TP.HCM", "Đà Lạt", TourCategory.DOMESTIC, BigDecimal.ZERO, new BigDecimal("5000000"), "1_TO_3_DAYS");
        assertEquals(1, filtered.size());

        when(tourRepository.searchTours(null, null, null, null, null, 1, 1)).thenReturn(List.of());
        assertTrue(tourService.searchTours("", "", null, null, null, "1_DAY").isEmpty());

        when(tourRepository.searchTours(null, null, null, null, null, 4, 100)).thenReturn(List.of(jpTour));
        when(visaRequirementRepository.findTourIdsWithCustomRequirements(List.of(101L))).thenReturn(Set.of());
        assertEquals(1, tourService.searchTours(null, null, null, null, null, "OVER_3_DAYS").size());

        // getTourById & getToursByVendor
        when(tourRepository.findById(101L)).thenReturn(Optional.of(jpTour));
        when(visaRequirementRepository.existsByTourId(101L)).thenReturn(false);
        assertEquals("Tour Nhật Bản Tokyo 5N4Đ", tourService.getTourById(101L).getTitle());

        when(tourRepository.findById(999L)).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> tourService.getTourById(999L));

        when(userRepository.findByEmail("vendorA@smarttravel.test")).thenReturn(Optional.of(vendorA));
        when(tourRepository.findByVendorId(10L)).thenReturn(List.of(dalatTour));
        assertEquals(1, tourService.getToursByVendor("vendorA@smarttravel.test").size());
    }

    @Test
    void updateTourResetsRejectedToPendingAndGuardsOwnershipAndSoftDeleteFallback() {
        Tour rejectedTour = Tour.builder()
                .title("Tour Bi Tu Choi")
                .price(new BigDecimal("4000000"))
                .category(TourCategory.NUOC_NGOAI)
                .status(TourStatus.REJECTED)
                .rejectionReason("Thieu anh bia")
                .vendor(vendorA)
                .build();
        rejectedTour.setId(201L);

        TourCreateRequest patch = new TourCreateRequest();
        patch.setTitle("Tour Da Chinh Sua");
        patch.setPrice(new BigDecimal("4500000"));
        patch.setCategory(TourCategory.DOMESTIC);
        patch.setClearVisaTemplate(true);
        patch.setGallery(List.of(" https://img.test/a.jpg ", "https://img.test/a.jpg", " "));

        when(tourRepository.findById(201L)).thenReturn(Optional.of(rejectedTour));
        when(userRepository.findByEmail("vendorB@smarttravel.test")).thenReturn(Optional.of(vendorB));
        when(userRepository.findByEmail("vendorA@smarttravel.test")).thenReturn(Optional.of(vendorA));
        when(userRepository.findByEmail("admin@smarttravel.test")).thenReturn(Optional.of(admin));
        when(tourRepository.save(any(Tour.class))).thenAnswer(inv -> inv.getArgument(0));
        when(visaRequirementRepository.existsByTourId(201L)).thenReturn(false);

        // Unauthorized vendor blocked
        assertThrows(BadRequestException.class, () -> tourService.updateTour(201L, patch, "vendorB@smarttravel.test"));

        // Owner updates rejected tour -> auto transitions back to PENDING_APPROVAL and clears reason
        TourResponse updated = tourService.updateTour(201L, patch, "vendorA@smarttravel.test");
        assertEquals(TourStatus.PENDING_APPROVAL, updated.getStatus());
        assertNull(updated.getRejectionReason());
        assertEquals(1, updated.getGallery().size());

        // Delete: unauthorized vendor blocked
        assertThrows(BadRequestException.class, () -> tourService.deleteTour(201L, "vendorB@smarttravel.test"));

        // Delete: FK constraint exception falls back to soft INACTIVE status
        doThrow(new RuntimeException("FK constraint booking exists")).when(tourRepository).delete(rejectedTour);
        tourService.deleteTour(201L, "admin@smarttravel.test");
        assertEquals(TourStatus.INACTIVE, rejectedTour.getStatus());
        verify(tourRepository).delete(rejectedTour);
    }
}
