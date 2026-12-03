package pt.ua.tqs.ecodelivery.port;

/** Port to the hub service: the platform asks a hub to release (unlock) or lock a bike parked there. */
public interface HubPort {

    /** Asks the hub {@code hubId} to release the bike {@code bikeId}. */
    void releaseBike(Long hubId, Long bikeId);

    /** DEC-16: asks the hub {@code hubId} to lock the bike {@code bikeId} that was returned there. */
    void lockBike(Long hubId, Long bikeId);
}
