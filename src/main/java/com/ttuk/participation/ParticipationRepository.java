package com.ttuk.participation;

import com.ttuk.participation.dto.JoinedHeadcount;
import com.ttuk.participation.dto.JoinedQuantity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Limit;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface  ParticipationRepository extends JpaRepository<Participation, Long> {

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Participation p
               set p.status = com.ttuk.participation.ParticipationStatus.CANCELED,
                   p.canceledBy = com.ttuk.participation.CanceledBy.BUYER,
                   p.canceledAt = :now,
                   p.updatedAt = :now
             where p.groupPurchase.id = :groupPurchaseId
               and p.member.id = :memberId
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
            """)
    int cancelJoinedByBuyer(@Param("groupPurchaseId") Long groupPurchaseId,
                     @Param("memberId") Long memberId,
                     @Param("now") LocalDateTime now);

    @Query("""
            select p.member.id
              from Participation p
             where p.groupPurchase.id = :groupPurchaseId
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
            """)
    List<Long> findJoinedMemberIds(@Param("groupPurchaseId") Long groupPurchaseId);

    @Query("""
            select count(p)
              from Participation p
             where p.groupPurchase.id = :groupPurchaseId
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
            """)
    long countJoined(@Param("groupPurchaseId") Long groupPurchaseId);

    @Query("""
            select case when count(p) > 0 then true else false end
              from Participation p
             where p.groupPurchase.id = :groupPurchaseId
               and p.member.id = :memberId
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
            """)
    boolean existsJoined(@Param("groupPurchaseId") Long groupPurchaseId,
                         @Param("memberId") Long memberId);

    @Transactional(propagation = Propagation.MANDATORY)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Participation p
               set p.status = com.ttuk.participation.ParticipationStatus.CANCELED,
                   p.canceledBy = com.ttuk.participation.CanceledBy.SYSTEM,
                   p.canceledAt = :now,
                   p.updatedAt = :now
             where p.groupPurchase.id = :groupPurchaseId
               and p.member.id in :memberIds
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
            """)
    int cancelJoinedBySystem(@Param("groupPurchaseId") Long groupPurchaseId,
                            @Param("memberIds") Collection<Long> memberIds,
                            @Param("now") LocalDateTime now);

    @Query("""
            select new com.ttuk.participation.dto.JoinedQuantity(p.groupPurchase.id, sum(p.quantity))
              from Participation p
             where p.groupPurchase.id in :groupPurchaseIds
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
             group by p.groupPurchase.id
            """)
    List<JoinedQuantity> sumJoinedQuantities(@Param("groupPurchaseIds") Collection<Long> groupPurchaseIds);

    @Query("""
            select new com.ttuk.participation.dto.JoinedHeadcount(p.groupPurchase.id, count(p))
              from Participation p
             where p.groupPurchase.id in :groupPurchaseIds
               and p.status = com.ttuk.participation.ParticipationStatus.JOINED
             group by p.groupPurchase.id
            """)
    List<JoinedHeadcount> countJoinedHeadcounts(@Param("groupPurchaseIds") Collection<Long> groupPurchaseIds);

    // uk_participation_joined_member(group_purchase_id, joined_member_id)로 찾는다.
    // joined_member_id는 JOINED일 때만 값이 있어 취소한 참여(NULL)는 > 비교에서 빠지고, 조건·정렬·끊기를 인덱스 하나로 처리한다.
    @Query("""
            select p.joinedMemberId
              from Participation p
             where p.groupPurchase.id = :groupPurchaseId
               and p.joinedMemberId > :afterMemberId
             order by p.joinedMemberId
            """)
    List<Long> findJoinedMemberIdsAfter(@Param("groupPurchaseId") Long groupPurchaseId,
                                        @Param("afterMemberId") long afterMemberId,
                                        Limit limit);

}