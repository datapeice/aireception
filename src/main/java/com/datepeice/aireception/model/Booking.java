package com.datepeice.aireception.model;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "bookings")
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class Booking {
    @Id
    private Long bookingId;
    private Long userId;
    private String bookingDate;
    private String bookingTime;
    private String bookingType;
    private String bookingStatus;
}
