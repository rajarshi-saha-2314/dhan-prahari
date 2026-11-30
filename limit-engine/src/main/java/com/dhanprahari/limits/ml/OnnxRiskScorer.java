package com.dhanprahari.limits.ml;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.util.Map;

/**
 * Runs the exported LightGBM model in-process with ONNX Runtime. The session is created once at startup and
 * is thread-safe for concurrent {@code run()} calls. Intra-op threads = 1: each call scores ONE row, so a
 * thread pool would only add hand-off latency and contend with request threads.
 */
public class OnnxRiskScorer implements AutoCloseable {

    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final String inputName;
    private final int probabilityOutput;

    public OnnxRiskScorer(byte[] model, String inputName, int probabilityOutput) {
        try {
            OrtSession.SessionOptions options = new OrtSession.SessionOptions();
            options.setIntraOpNumThreads(1);
            this.session = env.createSession(model, options);
        } catch (OrtException e) {
            throw new IllegalStateException("Cannot load ONNX risk model", e);
        }
        this.inputName = inputName;
        this.probabilityOutput = probabilityOutput;
    }

    /** @return fraud probability in [0, 1] */
    public double score(double[] features) {
        float[][] input = new float[1][features.length];
        for (int i = 0; i < features.length; i++) {
            input[0][i] = (float) features[i]; // the model was trained on float32, like train.py
        }
        try (OnnxTensor tensor = OnnxTensor.createTensor(env, input);
             OrtSession.Result result = session.run(Map.of(inputName, tensor))) {
            float[][] probabilities = (float[][]) result.get(probabilityOutput).getValue();
            return probabilities[0][1];
        } catch (OrtException e) {
            throw new IllegalStateException("ONNX scoring failed", e);
        }
    }

    @Override
    public void close() throws OrtException {
        session.close();
    }
}
