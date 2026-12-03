package com.portlite.shipment;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

interface MilestoneChangeRepository extends JpaRepository<MilestoneChange, Long> {

	List<MilestoneChange> findByShipmentIdOrderByIdDesc(long shipmentId);

}
