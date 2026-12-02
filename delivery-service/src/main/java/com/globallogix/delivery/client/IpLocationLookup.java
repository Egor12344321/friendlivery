package com.globallogix.delivery.client;

import java.util.Optional;

public interface IpLocationLookup {

    Optional<IpApiResponse> getUserLocationByIp(String ip, String userId);
}
