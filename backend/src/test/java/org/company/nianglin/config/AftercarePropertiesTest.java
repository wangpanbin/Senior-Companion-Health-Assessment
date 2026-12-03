package org.company.nianglin.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 诊后清单配置校验单测（ADR-0027）。
 *
 * <p>盯的是「配错了会在启动的十秒内炸掉，而不是让功能安静地不对」：
 * 当天档窗口、扫描上限都是这类阈值。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@DisplayName("诊后清单配置：启动期校验与当天档窗口")
class AftercarePropertiesTest {

    @Test
    @DisplayName("默认窗口 08:00–10:00，闭开区间 [start, end)")
    void defaultWindowShouldBe0800To1000() {
        AftercareProperties props = new AftercareProperties();
        props.validate();

        assertEquals(500, props.getScanBatch());
        assertTrue(props.inDayOfWindow(LocalTime.of(8, 0)));
        assertTrue(props.inDayOfWindow(LocalTime.of(9, 59)));
        assertFalse(props.inDayOfWindow(LocalTime.of(7, 59)));
        assertFalse(props.inDayOfWindow(LocalTime.of(10, 0)));
    }

    @Test
    @DisplayName("窗口可配：改成 09:00–09:30 后边界随之移动")
    void windowShouldBeConfigurable() {
        AftercareProperties props = new AftercareProperties();
        props.setDayOfWindowStart("09:00");
        props.setDayOfWindowEnd("09:30");
        props.validate();

        assertFalse(props.inDayOfWindow(LocalTime.of(8, 59)));
        assertTrue(props.inDayOfWindow(LocalTime.of(9, 0)));
        assertFalse(props.inDayOfWindow(LocalTime.of(9, 30)));
    }

    @Test
    @DisplayName("零长度窗口 → 启动失败（等于当天档永不发送）")
    void equalWindowShouldBeRejected() {
        AftercareProperties props = new AftercareProperties();
        props.setDayOfWindowStart("08:00");
        props.setDayOfWindowEnd("08:00");

        assertThrows(IllegalStateException.class, props::validate);
    }

    @Test
    @DisplayName("反向窗口 → 启动失败")
    void reversedWindowShouldBeRejected() {
        AftercareProperties props = new AftercareProperties();
        props.setDayOfWindowStart("10:00");
        props.setDayOfWindowEnd("08:00");

        assertThrows(IllegalStateException.class, props::validate);
    }

    @Test
    @DisplayName("时刻不是 HH:mm → 启动失败")
    void malformedTimeShouldBeRejected() {
        AftercareProperties props = new AftercareProperties();
        props.setDayOfWindowStart("8点");

        assertThrows(IllegalStateException.class, props::validate);
    }

    @Test
    @DisplayName("scan-batch = 0 → 启动失败（截断到 0 等于扫描永不执行）")
    void zeroScanBatchShouldBeRejected() {
        AftercareProperties props = new AftercareProperties();
        props.setScanBatch(0);

        assertThrows(IllegalStateException.class, props::validate);
    }

    @Test
    @DisplayName("未跑 validate 就判定窗口 → 直接抛错（不让当天档安静地永不发送）")
    void unvalidatedPropertiesShouldThrowOnWindowCheck() {
        AftercareProperties props = new AftercareProperties();

        assertThrows(IllegalStateException.class, () -> props.inDayOfWindow(LocalTime.of(9, 0)));
    }
}