package com.fintrack.mlbatch;

import com.google.protobuf.InvalidProtocolBufferException;
import org.tribuo.Example;
import org.tribuo.Model;
import org.tribuo.MutableDataset;
import org.tribuo.anomaly.AnomalyFactory;
import org.tribuo.anomaly.Event;
import org.tribuo.anomaly.libsvm.LibSVMAnomalyTrainer;
import org.tribuo.anomaly.libsvm.SVMAnomalyType;
import org.tribuo.common.libsvm.KernelType;
import org.tribuo.common.libsvm.SVMParameters;
import org.tribuo.impl.ArrayExample;
import org.tribuo.protos.core.ModelProto;
import org.tribuo.provenance.SimpleDataSourceProvenance;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One account's one-class SVM (Tribuo, RBF kernel) over {@link Features}. Trained only on the account's own
 * normal spending; at scoring time an expense whose decision score falls below the training scores' low
 * percentile is flagged. A flag alone never becomes an alert: {@link Explanation} must also hold.
 */
final class AnomalyModel {

    /** Share of training expenses treated as outliers by the SVM. */
    static final double NU = 0.05;
    /** Flag below this percentile of the training scores. */
    static final double THRESHOLD_PERCENTILE = 0.02;
    private static final AnomalyFactory FACTORY = new AnomalyFactory();

    private final Model<Event> model;
    private final Features.Scaler scaler;
    private final double threshold;
    private final String version;

    private AnomalyModel(Model<Event> model, Features.Scaler scaler, double threshold, String version) {
        this.model = model;
        this.scaler = scaler;
        this.threshold = threshold;
        this.version = version;
    }

    static AnomalyModel train(List<Features.Row> rows, String version) {
        Features.Scaler scaler = Features.Scaler.fit(rows.stream().map(Features.Row::numeric).toList());
        MutableDataset<Event> data = new MutableDataset<>(new SimpleDataSourceProvenance("fintrack-expenses",
                FACTORY), FACTORY);
        for (Features.Row r : rows) {
            data.add(example(r, scaler, AnomalyFactory.EXPECTED_EVENT));
        }
        SVMParameters<Event> params = new SVMParameters<>(new SVMAnomalyType(SVMAnomalyType.SVMMode.ONE_CLASS),
                KernelType.RBF);
        params.setNu(NU);
        params.setGamma(1.0 / Math.max(1, data.getFeatureMap().size()));
        Model<Event> model = new LibSVMAnomalyTrainer(params, 42L).train(data);
        AnomalyModel trained = new AnomalyModel(model, scaler, 0, version);
        double[] scores = rows.stream().mapToDouble(trained::score).sorted().toArray();
        double threshold = scores[(int) Math.floor(THRESHOLD_PERCENTILE * (scores.length - 1))];
        return new AnomalyModel(model, scaler, Math.min(threshold, 0), version);
    }

    @SuppressWarnings("unchecked")
    static AnomalyModel fromBytes(byte[] payload, String scalerJson, double threshold, String version) {
        try {
            Model<?> model = Model.deserialize(ModelProto.parseFrom(payload));
            if (!model.validate(Event.class)) {
                throw new IllegalStateException("Stored model is not an anomaly model");
            }
            return new AnomalyModel((Model<Event>) model, Features.Scaler.fromJson(scalerJson), threshold, version);
        } catch (InvalidProtocolBufferException e) {
            throw new IllegalStateException("Stored model can't be read", e);
        }
    }

    /** Higher is more normal; libsvm's one-class decision value is negative outside the learned region. */
    double score(Features.Row row) {
        return model.predict(example(row, scaler, AnomalyFactory.UNKNOWN_EVENT)).getOutput().getScore();
    }

    boolean isAnomalous(Features.Row row) {
        return score(row) < threshold;
    }

    byte[] toBytes() {
        return model.serialize().toByteArray();
    }

    Features.Scaler scaler() {
        return scaler;
    }

    double threshold() {
        return threshold;
    }

    String version() {
        return version;
    }

    private static Example<Event> example(Features.Row r, Features.Scaler scaler, Event label) {
        List<String> names = new ArrayList<>();
        List<Double> values = new ArrayList<>();
        for (Map.Entry<String, Double> e : r.numeric().entrySet()) {
            names.add(e.getKey());
            values.add(scaler.scale(e.getKey(), e.getValue()));
        }
        names.add(r.category());
        values.add(1.0);
        String[] n = names.toArray(String[]::new);
        double[] v = values.stream().mapToDouble(Double::doubleValue).toArray();
        return new ArrayExample<>(label, n, v);
    }
}
