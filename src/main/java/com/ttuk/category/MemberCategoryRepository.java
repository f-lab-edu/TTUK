package com.ttuk.category;

import com.ttuk.category.dto.CategorySubscriber;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface MemberCategoryRepository extends JpaRepository<MemberCategory, Long> {

    boolean existsByMemberIdAndCategoryId(Long memberId, Long categoryId);

    @Query("select mc.category.id from MemberCategory mc where mc.member.id = :memberId")
    List<Long> findCategoryIdsByMemberId(@Param("memberId") Long memberId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from MemberCategory mc where mc.member.id = :memberId and mc.category.id = :categoryId")
    int deleteByMemberIdAndCategoryId(@Param("memberId") Long memberId, @Param("categoryId") Long categoryId);

    // 구독자를 id 순서로 이어 읽는다(커서 방식). 앞 묶음의 마지막 subscriptionId를 afterId로 넘기면 그다음부터 나온다.
    // idx_member_category_category(category_id)에 PK가 함께 들어 있어 조건·정렬·끊기를 인덱스 하나로 처리한다.
    @Query("""
            select new com.ttuk.category.dto.CategorySubscriber(mc.id, mc.member.id)
              from MemberCategory mc
             where mc.category.id = :categoryId
               and mc.id > :afterId
             order by mc.id
            """)
    List<CategorySubscriber> findSubscribersAfter(@Param("categoryId") Long categoryId,
                                                  @Param("afterId") long afterId,
                                                  Limit limit);

}