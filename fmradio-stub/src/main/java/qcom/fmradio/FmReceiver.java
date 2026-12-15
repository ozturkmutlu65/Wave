/* Signatures only; the real classes come from the device (qcom.fmradio). */
package qcom.fmradio;

import android.content.Context;

public class FmReceiver extends FmTransceiver {
    public static final int FM_RX_SEARCHDIR_DOWN = 0;
    public static final int FM_RX_SEARCHDIR_UP = 1;
    public static final int FM_RX_DWELL_PERIOD_0S = 0;
    public static final int FM_RX_DWELL_PERIOD_1S = 1;
    public static final int FM_RX_DWELL_PERIOD_2S = 2;
    public static final int FM_RX_SRCH_MODE_SEEK = 0;
    public static final int FM_RX_SRCH_MODE_SCAN = 1;
    public static final int FM_RX_UNMUTE = 0;
    public static final int FM_RX_MUTE = 1;
    public static final int FM_RX_NORMAL_POWER_MODE = 0;
    public static final int FM_RX_LOW_POWER_MODE = 1;
    public static final int FM_RX_RDS_GRP_RT_EBL = 1;
    public static final int FM_RX_RDS_GRP_PS_EBL = 2;
    public static final int FM_RX_RDS_GRP_PS_SIMPLE_EBL = 4;
    public static final int FM_RX_RDS_GRP_AF_EBL = 8;
    public static final int FM_RX_RDS_GRP_ECC_EBL = 32;
    public static final int FM_RX_RDS_GRP_PTYN_EBL = 64;
    public static final int FM_RX_RDS_GRP_RT_PLUS_EBL = 128;

    public FmReceiver(String devicePath, FmRxEvCallbacksAdaptor callback)
            throws InstantiationException { throw new RuntimeException("stub"); }

    public boolean enable(FmConfig configSettings, Context appContext) { throw new RuntimeException("stub"); }
    public boolean disable(Context appContext) { throw new RuntimeException("stub"); }
    public boolean searchStations(int mode, int dwellPeriod, int direction) { throw new RuntimeException("stub"); }
    public boolean cancelSearch() { throw new RuntimeException("stub"); }
    public boolean setMuteMode(int mode) { throw new RuntimeException("stub"); }
    public boolean setStereoMode(boolean stereoEnable) { throw new RuntimeException("stub"); }
    public int getTunedFrequency() { throw new RuntimeException("stub"); }
    public FmRxRdsData getPSInfo() { throw new RuntimeException("stub"); }
    public FmRxRdsData getRTInfo() { throw new RuntimeException("stub"); }
    public boolean setPowerMode(int powerMode) { throw new RuntimeException("stub"); }
    public boolean setRawRdsGrpMask() { throw new RuntimeException("stub"); }
    public boolean registerRdsGroupProcessing(int fmGrpsToProc) { throw new RuntimeException("stub"); }
    public boolean enableAFjump(boolean enable) { throw new RuntimeException("stub"); }
    public int getRssi() { throw new RuntimeException("stub"); }
    public int getFMState() { throw new RuntimeException("stub"); }
    public void EnableSlimbus(int enable) { throw new RuntimeException("stub"); }
}
