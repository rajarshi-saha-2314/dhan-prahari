package com.dhanprahari.analytics.sink;

import com.dhanprahari.common.events.WindowMetric;

/** Where live aggregates go for the dashboard (Redis in production, an in-memory fake in tests). */
public interface MetricsSink {

    void write(WindowMetric metric);
}
