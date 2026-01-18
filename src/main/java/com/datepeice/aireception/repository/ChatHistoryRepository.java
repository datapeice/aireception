package com.datepeice.aireception.repository; // Создай пакет repository

import com.datepeice.aireception.model.ChatHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChatHistoryRepository extends JpaRepository<ChatHistory, Long> {

    List<ChatHistory> findByChatIdOrderByTimestampDesc(Long chatId, Pageable pageable);
}