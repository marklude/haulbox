package com.haulbox.parcel.service;

import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.repository.ParcelRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * Full-text / substring search across customer shipments & cross-dock parcels.
 */
@Service
public class ParcelSearchService {

    private final ParcelRepository parcelRepository;

    public ParcelSearchService(ParcelRepository parcelRepository) {
        this.parcelRepository = parcelRepository;
    }

    public ParcelSearchResult search(String rawQuery, String statusFilter) {
        String q = rawQuery == null ? "" : rawQuery.trim().toLowerCase(Locale.ROOT);
        String status = statusFilter == null ? "" : statusFilter.trim().toUpperCase(Locale.ROOT);

        if (q.isEmpty() && status.isEmpty()) {
            return new ParcelSearchResult(rawQuery, 0, List.of());
        }

        List<ParcelEntity> matches = parcelRepository.findAllByOrderByUpdatedAtDesc().stream()
                .filter(p -> status.isEmpty() || p.getStatus().name().equalsIgnoreCase(status))
                .filter(p -> q.isEmpty() || containsAny(q,
                        p.getTrackingNumber(), p.getCustomerName(), p.getOriginHub(),
                        p.getDestinationHub(), p.getDestinationCity(),
                        p.getOutboundTrailerCode(), p.getInboundDockDoor(), p.getOutboundDockDoor(),
                        p.getStatus().name()))
                .limit(20)
                .toList();

        return new ParcelSearchResult(rawQuery, matches.size(), matches);
    }

    private boolean containsAny(String needle, String... fields) {
        for (String field : fields) {
            if (field != null && field.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    public record ParcelSearchResult(
            String query,
            int totalMatches,
            List<ParcelEntity> parcels
    ) {}
}
