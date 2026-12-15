/* Signatures only; the real classes come from the device (qcom.fmradio). */
package qcom.fmradio;

public class FmRxEvCallbacksAdaptor {
    public void FmRxEvEnableReceiver() {}
    public void FmRxEvDisableReceiver() {}
    public void FmRxEvRadioReset() {}
    public void FmRxEvRadioTuneStatus(int freq) {}
    public void FmRxEvRdsLockStatus(boolean rdsAvail) {}
    public void FmRxEvStereoStatus(boolean stereo) {}
    public void FmRxEvServiceAvailable(boolean service) {}
    public void FmRxEvSearchInProgress() {}
    public void FmRxEvSearchCancelled() {}
    public void FmRxEvSearchComplete(int freq) {}
    public void FmRxEvSearchListComplete() {}
    public void FmRxEvRdsGroupData() {}
    public void FmRxEvRdsPsInfo() {}
    public void FmRxEvRdsRtInfo() {}
    public void FmRxEvRdsAfInfo() {}
    public void FmRxEvRTPlus() {}
    public void FmRxEvERTInfo() {}
    public void FmRxEvECCInfo() {}
    public void FmRxEvEnableSlimbus(int status) {}
    public void FmRxEvEnableSoftMute(int status) {}
}
