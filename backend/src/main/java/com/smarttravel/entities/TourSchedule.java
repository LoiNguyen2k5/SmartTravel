package com.smarttravel.entities;

import com.smarttravel.enums.TourScheduleStatus;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "tour_schedules")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TourSchedule extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tour_id", nullable = false)
    private Tour tour;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "max_participants", nullable = false)
    private Integer maxParticipants;

    @Column(name = "min_participants")
    @Builder.Default
    private Integer minParticipants = 10;

    @Column(name = "booked_count", nullable = false)
    @Builder.Default
    private Integer bookedCount = 0;

    @Column(name = "max_single_rooms")
    @Builder.Default
    private Integer maxSingleRooms = 4;

    @Column(name = "booked_single_rooms")
    @Builder.Default
    private Integer bookedSingleRooms = 0;

    @Column(name = "note", length = 255)
    @Builder.Default
    private String note = "Khởi hành định kỳ";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30)
    @Builder.Default
    private TourScheduleStatus status = TourScheduleStatus.OPEN;
}
