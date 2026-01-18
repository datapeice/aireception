package com.datepeice.aireception.model;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "chat_history")
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class ChatHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long chatId;

    @Column(nullable = false, length = 10000)
    private String content;

    @Column(nullable = false)
    private String role;

    private LocalDateTime timestamp;

    public ChatHistory(Long chatId, String content, String role) {
        this.chatId = chatId;
        this.content = content;
        this.role = role;
        this.timestamp = LocalDateTime.now();
    }
}
