package com.locadrive.flotte.repository;

import com.locadrive.flotte.model.Vehicle;
import com.locadrive.flotte.model.VehicleStatus;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory {@link VehicleRepository} seeded with sample vehicles for development and testing.
 */
public class InMemoryVehicleRepository implements VehicleRepository {

    private final ConcurrentHashMap<String, Vehicle> vehicles = new ConcurrentHashMap<>();

    public InMemoryVehicleRepository() {
    }

    public InMemoryVehicleRepository(Collection<Vehicle> initialVehicles) {
        Objects.requireNonNull(initialVehicles, "initialVehicles must not be null");
        for (Vehicle vehicle : initialVehicles) {
            save(vehicle);
        }
    }

    /**
     * Creates a repository pre-populated with the standard sample vehicles (VH-101, VH-102, VH-103).
     */
    public static InMemoryVehicleRepository withDefaultVehicles() {
        return new InMemoryVehicleRepository(List.of(
                new Vehicle("VH-101", "214-TUN-4510", "Renault", "Clio 5", VehicleStatus.AVAILABLE),
                new Vehicle("VH-102", "228-TUN-7821", "Peugeot", "208 GT", VehicleStatus.AVAILABLE),
                new Vehicle("VH-103", "235-TUN-1194", "Dacia", "Duster", VehicleStatus.AVAILABLE)
        ));
    }

    @Override
    public Optional<Vehicle> findById(String vehiculeId) {
        if (vehiculeId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(vehicles.get(vehiculeId));
    }

    @Override
    public boolean existsById(String vehiculeId) {
        return vehiculeId != null && vehicles.containsKey(vehiculeId);
    }

    @Override
    public List<Vehicle> findAll() {
        return List.copyOf(vehicles.values());
    }

    @Override
    public Vehicle save(Vehicle vehicle) {
        Objects.requireNonNull(vehicle, "vehicle must not be null");
        vehicles.put(vehicle.id(), vehicle);
        return vehicle;
    }
}
