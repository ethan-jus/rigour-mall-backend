package com.rigour.mall.support.api;

import java.time.LocalDateTime;
import java.util.List;

/** 员工从权限控制器进入，客户身份仅来自已认证的小程序会话。 */
public interface SupportDesk {
    enum Status { OPEN, IN_PROGRESS, PENDING_CONFIRM, RESOLVED }
    enum StaffAction { accept, assign, reply, note, resolve }
    enum CustomerAction { message, confirm, reopen }
    record Agent(long id, String name, String role) {}
    record Filter(String keyword, String category, String agent, Status status, int page) {}
    record Count(Status status, long amount) {}
    record Ticket(long id, String ticketNo, String subject, String category, Status status,
                  long customerId, String customerName, String phone, String clubName, String orderNo,
                  Long agentId, String agentName, String preview, String result, LocalDateTime resultAt,
                  LocalDateTime createdAt, LocalDateTime updatedAt, long version) {}
    record Message(long id, String senderType, String senderName, String kind, String text, LocalDateTime createdAt) {}
    record Conversation(Ticket ticket, List<Message> messages) {}
    record Page(List<Ticket> rows, long total, int page, List<Count> counts, List<Agent> agents) {}
    record Settings(String nickname, Boolean online, String workStart, String workEnd, String hotline,
                    String welcome, String responseNote, long version) {}
    record Submission(String category, String subject, String text, String orderNo) {}
    record Change(long version, String text, Long agentId, Boolean resolved) {}
    record Write(long id, boolean replayed) {}

    Page search(Filter filter);
    Page mine(long customerId, int page);
    Conversation forStaff(long id);
    Conversation forCustomer(long customerId, long id);
    Write submit(long customerId, Submission submission, String key);
    Write handle(long staffId, String name, long id, StaffAction action, Change change, String key);
    Write respond(long customerId, long id, CustomerAction action, Change change, String key);
    Settings settings();
    Write configure(long staffId, Settings settings, String key);
}
