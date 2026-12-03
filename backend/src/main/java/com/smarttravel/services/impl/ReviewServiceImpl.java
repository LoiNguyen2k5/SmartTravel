package com.smarttravel.services.impl;

import com.smarttravel.dto.request.ReviewCreateRequest;
import com.smarttravel.dto.response.ReviewResponse;
import com.smarttravel.entities.Review;
import com.smarttravel.entities.Tour;
import com.smarttravel.entities.User;
import com.smarttravel.enums.BookingStatus;
import com.smarttravel.exceptions.BadRequestException;
import com.smarttravel.exceptions.ResourceNotFoundException;
import com.smarttravel.repositories.BookingRepository;
import com.smarttravel.repositories.ReviewRepository;
import com.smarttravel.repositories.TourRepository;
import com.smarttravel.repositories.UserRepository;
import com.smarttravel.services.ReviewService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewServiceImpl implements ReviewService {

    private final ReviewRepository reviewRepository;
    private final TourRepository tourRepository;
    private final UserRepository userRepository;
    private final BookingRepository bookingRepository;

    @Override
    public boolean checkEligibility(Long tourId, String userEmail) {
        if (userEmail == null || tourId == null) return false;
        User user = userRepository.findByEmail(userEmail).orElse(null);
        if (user == null) return false;
        return bookingRepository.existsByUserIdAndTourIdAndStatus(user.getId(), tourId, BookingStatus.COMPLETED);
    }

    @Override
    @Transactional
    public ReviewResponse createReview(ReviewCreateRequest request, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User", "email", userEmail));

        Tour tour = tourRepository.findById(request.getTourId())
                .orElseThrow(() -> new ResourceNotFoundException("Tour", "id", request.getTourId()));

        boolean hasCompletedTour = bookingRepository.existsByUserIdAndTourIdAndStatus(
                user.getId(), tour.getId(), BookingStatus.COMPLETED);
        if (!hasCompletedTour) {
            throw new BadRequestException("Chỉ khách hàng đã hoàn thành chuyến đi (trạng thái COMPLETED) mới có thể viết đánh giá cho tour này.");
        }

        Review review = Review.builder()
                .user(user)
                .tour(tour)
                .rating(request.getRating())
                .comment(request.getComment())
                .imageUrl(request.getImageUrl())
                .build();

        Review savedReview = reviewRepository.save(review);
        return mapToReviewResponse(savedReview);
    }

    @Override
    public List<ReviewResponse> getReviewsByTourId(Long tourId) {
        return reviewRepository.findByTourId(tourId).stream()
                .map(this::mapToReviewResponse)
                .collect(Collectors.toList());
    }

    @Override
    public List<ReviewResponse> getAllReviews() {
        return reviewRepository.findAll().stream()
                .map(this::mapToReviewResponse)
                .collect(Collectors.toList());
    }

    private ReviewResponse mapToReviewResponse(Review review) {
        Long userId = null;
        String userName = "Khách hàng SmartTravel";
        String userAvatar = null;
        try {
            User author = review.getUser();
            if (author != null) {
                userId = author.getId();
                if (author.getFullName() != null && !author.getFullName().isBlank()) {
                    userName = author.getFullName();
                }
                userAvatar = author.getAvatarUrl();
            }
        } catch (jakarta.persistence.EntityNotFoundException ignored) {
            // Tài khoản người dùng đã bị xóa khỏi CSDL nhưng vẫn giữ nguyên đánh giá xác thực của tour
        }

        Long tourId = null;
        try {
            if (review.getTour() != null) {
                tourId = review.getTour().getId();
            }
        } catch (jakarta.persistence.EntityNotFoundException ignored) {}

        return ReviewResponse.builder()
                .id(review.getId())
                .tourId(tourId)
                .userId(userId)
                .userName(userName)
                .userAvatar(userAvatar)
                .rating(review.getRating())
                .comment(review.getComment())
                .imageUrl(review.getImageUrl())
                .createdAt(review.getCreatedAt())
                .build();
    }
}
