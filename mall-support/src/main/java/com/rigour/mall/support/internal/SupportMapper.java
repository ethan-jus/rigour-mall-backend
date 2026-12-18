package com.rigour.mall.support.internal;

import com.rigour.mall.support.api.SupportDesk.*;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
interface SupportMapper {
    record Member(String name, Long clubId, String orderNo) {}
    record State(Status status, Long agentId, long version, long publicVersion) {}
    record Receipt(long id, String actorType, long actorId, String requestKey, String fingerprint,
                   long targetId, String actionCode) {}

    List<Count> counts(@Param("owner") Long owner);
    long total(@Param("filter") Filter filter, @Param("owner") Long owner);
    List<Ticket> search(@Param("filter") Filter filter, @Param("owner") Long owner, @Param("offset") long offset);
    Ticket ticket(@Param("id") long id, @Param("owner") Long owner);
    List<Message> messages(@Param("id") long id, @Param("owner") Long owner);
    List<Agent> agents(@Param("id") Long id);
    Member member(@Param("id") long id, @Param("orderNo") String orderNo);
    State lock(@Param("id") long id, @Param("owner") Long owner);
    void insertTicket(@Param("id") long id, @Param("owner") long owner, @Param("member") Member member,
                      @Param("subject") String subject, @Param("category") String category);
    void append(@Param("id") long id, @Param("ticket") long ticket, @Param("staff") Long staff,
                @Param("sender") long sender, @Param("name") String name, @Param("kind") String kind,
                @Param("text") String text);
    int update(@Param("id") long id, @Param("version") long version, @Param("staff") Long staff,
               @Param("status") Status status, @Param("agent") Long agent, @Param("internal") boolean internal,
               @Param("result") String result);
    Settings settings();
    int configure(@Param("staff") long staff, @Param("s") Settings settings);
    void reserve(Receipt request);
    Receipt receipt(Receipt request);
}
