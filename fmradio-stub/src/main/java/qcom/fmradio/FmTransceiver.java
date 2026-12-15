/* Signatures only; the real classes come from the device (qcom.fmradio). */
package qcom.fmradio;

public class FmTransceiver {
    public static final int FMState_Turned_Off = 0;
    public static final int FMState_Rx_Turned_On = 1;
    public static final int FMState_Tx_Turned_On = 2;
    public static final int FMState_Srch_InProg = 3;
    public static final int subPwrLevel_FMRx_Starting = 4;
    public static final int subPwrLevel_FMTurning_Off = 6;

    public static final int FM_US_BAND = 0;
    public static final int FM_EU_BAND = 1;
    public static final int FM_JAPAN_STANDARD_BAND = 2;
    public static final int FM_JAPAN_WIDE_BAND = 3;
    public static final int FM_USER_DEFINED_BAND = 4;

    public static final int FM_CHSPACE_200_KHZ = 0;
    public static final int FM_CHSPACE_100_KHZ = 1;
    public static final int FM_CHSPACE_50_KHZ = 2;

    public static final int FM_DE_EMP75 = 0;
    public static final int FM_DE_EMP50 = 1;

    public static final int FM_RDS_STD_RBDS = 0;
    public static final int FM_RDS_STD_RDS = 1;
    public static final int FM_RDS_STD_NONE = 2;

    public boolean configure(FmConfig configSettings) { throw new RuntimeException("stub"); }
    public boolean setStation(int frequencyKHz) { throw new RuntimeException("stub"); }
    public boolean getInternalAntenna() { throw new RuntimeException("stub"); }
    public boolean setInternalAntenna(boolean intAnt) { throw new RuntimeException("stub"); }
}
