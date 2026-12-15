package com.globallogix.delivery.service;

import com.globallogix.delivery.entity.Delivery;
public interface EventPublisher {
    void enqueueDeliveryCreated(Delivery delivery);
    void enqueueHandoverConfirmed(Delivery delivery);
    void enqueueDeliveryPickedUp(Delivery delivery);
    void enqueueDeliveryCompleted(Delivery delivery);
    void enqueueDeliveryAssigned(Delivery delivery);
    void enqueueDeliveryCancelled(Delivery delivery);
}
