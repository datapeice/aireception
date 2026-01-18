package com.datepeice.aireception.service;

import com.datepeice.aireception.model.Booking;
import com.datepeice.aireception.model.User;
import com.datepeice.aireception.repository.BookingRepository;
import com.datepeice.aireception.repository.UserRepository;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

import java.io.IOException;
import java.io.InputStream;
import java.io.FileInputStream;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final UserRepository userRepository;
    private final GoogleSheetsService googleSheetsService;
    private final Map<String, Integer> serviceDurations = new HashMap<>();
    private final Map<String, String> serviceNames = new HashMap<>();

    public BookingService(BookingRepository bookingRepository, UserRepository userRepository, GoogleSheetsService googleSheetsService) {
        this.bookingRepository = bookingRepository;
        this.userRepository = userRepository;
        this.googleSheetsService = googleSheetsService;
    }

    @PostConstruct
    public void init() {
        loadServices();
        syncToSheets();
    }

    private void loadServices() {
        try {
            InputStream is = null;
            try {
                is = new FileInputStream("config/knowledge_base.json");
            } catch (Exception e) {
                try {
                    is = new FileInputStream("knowledge_base.json");
                } catch (Exception ex) {
                    is = getClass().getResourceAsStream("/knowledge_base.json");
                }
            }

            if (is != null) {
                ObjectMapper mapper = new ObjectMapper();
                JsonNode root = mapper.readTree(is);
                JsonNode catalog = root.path("service_catalog");
                if (catalog.isArray()) {
                    for (JsonNode service : catalog) {
                        String id = service.path("id").asText();
                        String name = service.path("name").asText();
                        int duration = service.path("duration_min").asInt();
                        serviceDurations.put(id, duration);
                        serviceNames.put(id, name);
                    }
                }
                serviceNames.put("Consultation", "Консультация");
                serviceNames.put("combos", "Комплекс");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void syncToSheets() {
        try {
            List<List<Object>> rows = new ArrayList<>();
            List<Booking> bookings = bookingRepository.findAll();

            for (Booking b : bookings) {
                User user = userRepository.findById(b.getUserId()).orElse(new User(b.getUserId(), "Unknown", "Unknown"));
                String serviceName = serviceNames.getOrDefault(b.getBookingType(), b.getBookingType());
                String createdTime = java.time.Instant.ofEpochMilli(b.getBookingId()).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));

                rows.add(Arrays.asList(
                    createdTime,
                    b.getBookingDate(),
                    b.getBookingTime(),
                    user.getName() != null ? user.getName() : "Unknown",
                    user.getNumber() != null ? user.getNumber() : "Unknown",
                    serviceName,
                    String.valueOf(b.getUserId()),
                    b.getBookingStatus(),
                    String.valueOf(b.getBookingId())
                ));
            }
            googleSheetsService.syncFullList(rows);
        } catch (IOException e) {
            System.err.println("Error syncing to sheets: " + e.getMessage());
        }
    }

    public User saveUser(Long chatId, String name, String phoneNumber) {
        User user = userRepository.findById(chatId).orElse(new User(chatId, null, null));
        if (name != null) user.setName(name);
        if (phoneNumber != null) user.setNumber(phoneNumber);
        return userRepository.save(user);
    }

    public User getUser(Long chatId) {
        return userRepository.findById(chatId).orElse(null);
    }

    public List<String> getAvailableSlots(String serviceType) {
        int durationMin = serviceDurations.getOrDefault(serviceType, 60);
        int slotDurationMin = durationMin + 20;

        List<Booking> bookings = bookingRepository.findAll();
        List<String> validSlots = new ArrayList<>();

        java.time.LocalDateTime cursor = java.time.LocalDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0);
        if (cursor.getHour() >= 22) {
             cursor = cursor.plusDays(1).withHour(10);
        } else if (cursor.getHour() < 10) {
             cursor = cursor.withHour(10);
        }

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
        int checks = 0;

        while (validSlots.size() < 3 && checks < 1000) {
             checks++;

             if (cursor.getHour() < 10) {
                 cursor = cursor.withHour(10);
                 continue;
             }
             if (cursor.getHour() >= 22) {
                 cursor = cursor.plusDays(1).withHour(10);
                 continue;
             }

             final java.time.LocalDateTime slotStart = cursor;
             final java.time.LocalDateTime slotEnd = cursor.plusMinutes(slotDurationMin);

             boolean overlap = false;
             for (Booking b : bookings) {
                 if ("CANCELLED".equals(b.getBookingStatus())) continue;
                 try {
                     java.time.LocalDateTime bStart = java.time.LocalDateTime.parse(b.getBookingDate() + " " + b.getBookingTime(), formatter);
                     int bDuration = serviceDurations.getOrDefault(b.getBookingType(), 60) + 20;
                     java.time.LocalDateTime bEnd = bStart.plusMinutes(bDuration);

                     if (slotStart.isBefore(bEnd) && slotEnd.isAfter(bStart)) {
                         overlap = true;
                         break;
                     }
                 } catch (Exception e) {
                     // Ignore parse errors
                 }
             }

             if (!overlap) {
                 validSlots.add(slotStart.format(formatter));
                 cursor = cursor.plusMinutes(30);
             } else {
                 cursor = cursor.plusMinutes(30);
             }
        }

        return validSlots;
    }

    public boolean isSlotAvailable(String dateTimeStr, String serviceType) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
        try {
            java.time.LocalDateTime newStart = java.time.LocalDateTime.parse(dateTimeStr, formatter);
            int newDuration = serviceDurations.getOrDefault(serviceType, 60) + 20;
            java.time.LocalDateTime newEnd = newStart.plusMinutes(newDuration);

            if (newStart.isBefore(java.time.LocalDateTime.now())) {
                return false;
            }

            List<Booking> bookings = bookingRepository.findAll();
            for (Booking b : bookings) {
                if ("CANCELLED".equals(b.getBookingStatus())) continue;
                try {
                    java.time.LocalDateTime bStart = java.time.LocalDateTime.parse(b.getBookingDate() + " " + b.getBookingTime(), formatter);
                    int bDuration = serviceDurations.getOrDefault(b.getBookingType(), 60) + 20;
                    java.time.LocalDateTime bEnd = bStart.plusMinutes(bDuration);

                    if (newStart.isBefore(bEnd) && newEnd.isAfter(bStart)) {
                        return false;
                    }
                } catch (Exception e) {
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public Booking createBooking(Long userId, String dateTimeStr, String serviceType) {
        if (!isSlotAvailable(dateTimeStr, serviceType)) {
            return null;
        }

        String[] parts = dateTimeStr.split(" ");
        String date = parts[0];
        String time = parts[1];

        long id = System.currentTimeMillis();

        Booking booking = new Booking(id, userId, date, time, serviceType, "CONFIRMED");
        bookingRepository.save(booking);

        try {
            User user = userRepository.findById(userId).orElse(new User(userId, "Unknown", "Unknown"));
            String serviceName = serviceNames.getOrDefault(serviceType, serviceType);
            String createdTime = java.time.LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));

            googleSheetsService.addBooking(Arrays.asList(
                    createdTime,
                    date,
                    time,
                    user.getName() != null ? user.getName() : "Unknown",
                    user.getNumber() != null ? user.getNumber() : "Unknown",
                    serviceName,
                    String.valueOf(userId),
                    "CONFIRMED",
                    String.valueOf(id)
            ));
        } catch (IOException e) {
            System.err.println("Error adding booking to sheets: " + e.getMessage());
        }

        return booking;
    }

    public List<Booking> getUserBookings(Long userId) {
        return bookingRepository.findAll().stream()
                .filter(b -> b.getUserId().equals(userId) && !"CANCELLED".equals(b.getBookingStatus()))
                .collect(Collectors.toList());
    }

    public void cancelBooking(Long bookingId) {
        Optional<Booking> bookingOpt = bookingRepository.findById(bookingId);
        if (bookingOpt.isPresent()) {
            Booking booking = bookingOpt.get();
            booking.setBookingStatus("CANCELLED");
            bookingRepository.save(booking);

            try {
                googleSheetsService.updateBookingStatus(String.valueOf(bookingId), "CANCELLED");
            } catch (IOException e) {
                System.err.println("Error updating cancellation in sheets: " + e.getMessage());
            }
        }
    }
}

