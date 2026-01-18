package com.datepeice.aireception.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleCredential;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.services.sheets.v4.Sheets;
import com.google.api.services.sheets.v4.SheetsScopes;
import com.google.api.services.sheets.v4.model.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.FileInputStream;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@Service
public class GoogleSheetsService {

    private static final String APPLICATION_NAME = "AI Reception";
    @Value("${spreadsheet.id}")
    public void setSpreadsheetId(String spreadsheetId) {
        GoogleSheetsService.SPREADSHEET_ID = spreadsheetId;
    }
    private static String SPREADSHEET_ID;

    private static final int SHEET_ID = 0;

    private final Sheets sheetsService;

    public GoogleSheetsService() throws IOException, GeneralSecurityException {
        InputStream jsonStream = null;
        try {
            jsonStream = new FileInputStream("config/google-service.json");
        } catch (IOException e) {
             try {
                jsonStream = new FileInputStream("google-service.json");
             } catch (IOException ex) {
                System.out.println("Could not find google-service.json in filesystem, trying classpath...");
             }
        }

        if (jsonStream == null) {
            jsonStream = getClass().getResourceAsStream("/google-service.json");
        }

        if (jsonStream == null) {
            throw new IOException("Resource not found: /google-service.json");
        }

        GoogleCredential credential = GoogleCredential.fromStream(jsonStream)
                .createScoped(Collections.singleton(SheetsScopes.SPREADSHEETS));

        this.sheetsService = new Sheets.Builder(
                GoogleNetHttpTransport.newTrustedTransport(),
                GsonFactory.getDefaultInstance(),
                credential)
                .setApplicationName(APPLICATION_NAME)
                .build();
    }

    public void addBooking(List<Object> rowData) throws IOException {
        ValueRange body = new ValueRange().setValues(Collections.singletonList(rowData));
        sheetsService.spreadsheets().values()
                .append(SPREADSHEET_ID, "A:I", body)
                .setValueInputOption("USER_ENTERED")
                .execute();

    }
    
    public List<List<Object>> getAllBookings() throws IOException {
        ValueRange response = sheetsService.spreadsheets().values()
                .get(SPREADSHEET_ID, "A:I")
                .execute();
        return response.getValues();
    }

    public void updateBookingStatus(String bookingId, String status) throws IOException {
        List<List<Object>> values = getAllBookings();
        if (values == null || values.isEmpty()) return;

        for (int i = 0; i < values.size(); i++) {
            List<Object> row = values.get(i);
            if (row.size() > 8 && row.get(8).toString().equals(bookingId)) {
                String range = "H" + (i + 1);
                ValueRange body = new ValueRange().setValues(Collections.singletonList(Collections.singletonList(status)));
                sheetsService.spreadsheets().values()
                        .update(SPREADSHEET_ID, range, body)
                        .setValueInputOption("RAW")
                        .execute();
                return;
            }
        }
    }

    public void syncFullList(List<List<Object>> allRows) throws IOException {
        ClearValuesRequest requestBody = new ClearValuesRequest();
        sheetsService.spreadsheets().values()
                .clear(SPREADSHEET_ID, "A:I", requestBody)
                .execute();

        List<Object> headers = Arrays.asList(
            "Создано", "Дата записи", "Время записи", "Клиент", "Телефон",
            "Услуга", "Telegram ID", "Статус", "ID"
        );

        List<List<Object>> data = new ArrayList<>();
        data.add(headers);
        data.addAll(allRows);

        ValueRange body = new ValueRange().setValues(data);
        sheetsService.spreadsheets().values()
                .update(SPREADSHEET_ID, "A1", body)
                .setValueInputOption("USER_ENTERED")
                .execute();

        setupFormatting();
    }

    private void setupFormatting() throws IOException {
        List<Request> requests = new ArrayList<>();

        requests.add(new Request().setRepeatCell(new RepeatCellRequest()
                .setRange(new GridRange().setSheetId(SHEET_ID).setStartRowIndex(0).setEndRowIndex(1))
                .setCell(new CellData().setUserEnteredFormat(new CellFormat()
                        .setBackgroundColor(new Color().setRed(0.8f).setGreen(0.8f).setBlue(0.8f))
                        .setTextFormat(new TextFormat().setBold(true))))
                .setFields("userEnteredFormat(backgroundColor,textFormat)")));

        requests.add(new Request().setAddConditionalFormatRule(new AddConditionalFormatRuleRequest()
                .setRule(new ConditionalFormatRule()
                        .setRanges(Collections.singletonList(new GridRange().setSheetId(SHEET_ID).setStartColumnIndex(7).setEndColumnIndex(8).setStartRowIndex(1)))
                        .setBooleanRule(new BooleanRule()
                                .setCondition(new BooleanCondition().setType("TEXT_EQ").setValues(Collections.singletonList(new ConditionValue().setUserEnteredValue("CONFIRMED"))))
                                .setFormat(new CellFormat().setBackgroundColor(new Color().setRed(0.8f).setGreen(1.0f).setBlue(0.8f)))))
                .setIndex(0)));

        requests.add(new Request().setAddConditionalFormatRule(new AddConditionalFormatRuleRequest()
                .setRule(new ConditionalFormatRule()
                        .setRanges(Collections.singletonList(new GridRange().setSheetId(SHEET_ID).setStartColumnIndex(7).setEndColumnIndex(8).setStartRowIndex(1)))
                        .setBooleanRule(new BooleanRule()
                                .setCondition(new BooleanCondition().setType("TEXT_EQ").setValues(Collections.singletonList(new ConditionValue().setUserEnteredValue("CANCELLED"))))
                                .setFormat(new CellFormat().setBackgroundColor(new Color().setRed(1.0f).setGreen(0.8f).setBlue(0.8f)))))
                .setIndex(1)));

        BatchUpdateSpreadsheetRequest body = new BatchUpdateSpreadsheetRequest().setRequests(requests);
        sheetsService.spreadsheets().batchUpdate(SPREADSHEET_ID, body).execute();
    }
}
