package org.example.repository;

import jakarta.persistence.LockModeType;
import org.example.entity.Order;
import org.example.entity.OrderStatus;
import org.example.entity.OrderType;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(long id);

    @Query("select distinct o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findByIdWithItems(@Param("id") Long id);

    @Query("""
            select distinct o from Order o
            left join fetch o.items
            where o.id in :ids
            order by o.createdAt desc, o.id desc""")
    List<Order> findAllWithItemsByIdIn(@Param("ids") Collection<Long> ids);

    // Step 1 (ID-only) queries avoid HHH90003004 in-memory pagination and enable covering index scans.
    @Query("select o.id from Order o where o.userId = :userId order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUser(@Param("userId") Long userId, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndType(@Param("userId") Long userId, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.status in :statuses order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndStatuses(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, Pageable pageable);

    @Query("select o.id from Order o where o.userId = :userId and o.status in :statuses and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByUserAndStatusesAndType(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o where o.status in :statuses order by o.createdAt desc, o.id desc")
    List<Long> findIdsByStatuses(@Param("statuses") Collection<OrderStatus> statuses, Pageable pageable);

    @Query("select o.id from Order o where o.status in :statuses and o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findIdsByStatusesAndType(@Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type, Pageable pageable);

    @Query("select o.id from Order o order by o.createdAt desc, o.id desc")
    List<Long> findAllIds(Pageable pageable);

    @Query("select o.id from Order o where o.orderType = :type order by o.createdAt desc, o.id desc")
    List<Long> findAllIdsByType(@Param("type") OrderType type, Pageable pageable);

    @Query("select count(o) from Order o where o.userId = :userId")
    long countByUser(@Param("userId") Long userId);

    @Query("select count(o) from Order o where o.userId = :userId and o.orderType = :type")
    long countByUserAndType(@Param("userId") Long userId, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.userId = :userId and o.status in :statuses")
    long countByUserAndStatuses(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses);

    @Query("select count(o) from Order o where o.userId = :userId and o.status in :statuses and o.orderType = :type")
    long countByUserAndStatusesAndType(@Param("userId") Long userId, @Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.status in :statuses")
    long countByStatuses(@Param("statuses") Collection<OrderStatus> statuses);

    @Query("select count(o) from Order o where o.status in :statuses and o.orderType = :type")
    long countByStatusesAndType(@Param("statuses") Collection<OrderStatus> statuses, @Param("type") OrderType type);

    @Query("select count(o) from Order o where o.orderType = :type")
    long countByOrderType(@Param("type") OrderType type);

    default List<Order> findPage(Long userId, Collection<OrderStatus> statuses, OrderType type, int page, int size) {
        if (statuses != null && statuses.isEmpty()) {
            return List.of();
        }
        boolean filterStatuses = statuses != null && statuses.size() < OrderStatus.values().length;
        Pageable pageable = PageRequest.of(page, size);
        List<Long> ids;
        if (userId != null) {
            if (filterStatuses) {
                ids = type == null
                        ? findIdsByUserAndStatuses(userId, statuses, pageable)
                        : findIdsByUserAndStatusesAndType(userId, statuses, type, pageable);
            } else {
                ids = type == null
                        ? findIdsByUser(userId, pageable)
                        : findIdsByUserAndType(userId, type, pageable);
            }
        } else {
            if (filterStatuses) {
                ids = type == null
                        ? findIdsByStatuses(statuses, pageable)
                        : findIdsByStatusesAndType(statuses, type, pageable);
            } else {
                ids = type == null
                        ? findAllIds(pageable)
                        : findAllIdsByType(type, pageable);
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        return findAllWithItemsByIdIn(ids);
    }

    default long countMatching(Long userId, Collection<OrderStatus> statuses, OrderType type) {
        if (statuses != null && statuses.isEmpty()) {
            return 0L;
        }
        boolean filterStatuses = statuses != null && statuses.size() < OrderStatus.values().length;
        if (userId != null) {
            if (filterStatuses) {
                return type == null
                        ? countByUserAndStatuses(userId, statuses)
                        : countByUserAndStatusesAndType(userId, statuses, type);
            }
            return type == null ? countByUser(userId) : countByUserAndType(userId, type);
        }
        if (filterStatuses) {
            return type == null
                    ? countByStatuses(statuses)
                    : countByStatusesAndType(statuses, type);
        }
        return type == null ? count() : countByOrderType(type);
    }
}
