package com.localdrive.reservation.client;

import com.google.protobuf.CodedInputStream;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.WireFormat;
import com.localdrive.reservation.config.FlotteProperties;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.Deadline;
import io.grpc.ManagedChannel;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.ClientCalls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

/**
 * Real flotte-service transport, active for every profile except "stub".
 *
 * <p>Both RPCs are unary and carry the same three string fields. Until flotte.proto is
 * available, the protobuf frames are written/read directly with field numbers 1 = vehiculeId,
 * 2 = dateDebut, 3 = dateFin and response field 1 = result. Replace this mapping with the
 * generated stubs when the contract arrives; the public {@link FlotteClient} API stays unchanged.</p>
 */
@Component
@Profile("!stub")
public class GrpcFlotteClient implements FlotteClient {

    private static final Logger log = LoggerFactory.getLogger(GrpcFlotteClient.class);

    private final Channel channel;
    private final MethodDescriptor<byte[], byte[]> verifierDisponibilite;
    private final MethodDescriptor<byte[], byte[]> bloquerVehicule;
    private final long deadlineMs;

    public GrpcFlotteClient(ManagedChannel channel, FlotteProperties properties) {
        this.channel = channel;
        this.deadlineMs = properties.deadlineMs();
        this.verifierDisponibilite = method(properties.serviceName(), "VerifierDisponibilite");
        this.bloquerVehicule = method(properties.serviceName(), "BloquerVehicule");
    }

    @Override
    public boolean verifierDisponibilite(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        byte[] response = call(verifierDisponibilite, encode(vehiculeId, dateDebut, dateFin));
        return readBool(response);
    }

    @Override
    public void bloquerVehicule(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        call(bloquerVehicule, encode(vehiculeId, dateDebut, dateFin));
    }

    private byte[] call(MethodDescriptor<byte[], byte[]> method, byte[] request) {
        CallOptions callOptions = CallOptions.DEFAULT.withDeadline(
                Deadline.after(deadlineMs, TimeUnit.MILLISECONDS));
        try {
            return ClientCalls.blockingUnaryCall(channel, method, callOptions, request);
        } catch (StatusRuntimeException ex) {
            Status.Code code = ex.getStatus().getCode();
            log.debug("flotte-service call {} failed with {}", method.getFullMethodName(), code);
            switch (code) {
                case NOT_FOUND -> throw new VehiculeNotFoundException("Vehicle not found in flotte-service");
                case FAILED_PRECONDITION -> throw new VehiculeIndisponibleException(
                        "Vehicle is not available in flotte-service");
                case DEADLINE_EXCEEDED -> throw new FlotteTimeoutException(
                        "flotte-service deadline exceeded");
                case UNAVAILABLE, CANCELLED, INTERNAL, UNKNOWN -> throw new FlotteUnavailableException(
                        "flotte-service unavailable: " + ex.getStatus().getDescription());
                default -> throw new FlotteUnavailableException(
                        "flotte-service error " + code + ": " + ex.getStatus().getDescription());
            }
        }
    }

    private MethodDescriptor<byte[], byte[]> method(String serviceName, String methodName) {
        return MethodDescriptor.<byte[], byte[]>newBuilder()
                .setType(MethodDescriptor.MethodType.UNARY)
                .setFullMethodName(MethodDescriptor.generateFullMethodName(serviceName, methodName))
                .setRequestMarshaller(BYTES_MARSHALLER)
                .setResponseMarshaller(BYTES_MARSHALLER)
                .build();
    }

    private static byte[] encode(String vehiculeId, LocalDate dateDebut, LocalDate dateFin) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            CodedOutputStream out = CodedOutputStream.newInstance(buffer);
            out.writeString(1, vehiculeId == null ? "" : vehiculeId);
            out.writeString(2, dateDebut == null ? "" : dateDebut.toString());
            out.writeString(3, dateFin == null ? "" : dateFin.toString());
            out.flush();
        } catch (IOException ex) {
            throw new FlotteUnavailableException("could not encode flotte-service request", ex);
        }
        return buffer.toByteArray();
    }

    private static boolean readBool(byte[] response) {
        if (response == null || response.length == 0) {
            throw new FlotteUnavailableException("empty response from flotte-service");
        }
        CodedInputStream in = CodedInputStream.newInstance(response);
        try {
            int tag;
            while ((tag = in.readTag()) != 0) {
                int field = WireFormat.getTagFieldNumber(tag);
                if (field == 1 && WireFormat.getTagWireType(tag) == WireFormat.WIRETYPE_VARINT) {
                    return in.readBool();
                }
                in.skipField(tag);
            }
        } catch (IOException ex) {
            throw new FlotteUnavailableException("could not decode flotte-service response", ex);
        }
        throw new FlotteUnavailableException("flotte-service response did not contain a boolean result");
    }

    private static final MethodDescriptor.Marshaller<byte[]> BYTES_MARSHALLER =
            new MethodDescriptor.Marshaller<>() {
                @Override
                public InputStream stream(byte[] value) {
                    return new java.io.ByteArrayInputStream(value);
                }

                @Override
                public byte[] parse(InputStream stream) {
                    try {
                        return stream.readAllBytes();
                    } catch (IOException ex) {
                        throw new FlotteUnavailableException("could not read flotte-service response", ex);
                    }
                }
            };
}
