package ru.gosha.akvilontv.update;
/** Explicit independent gating signals from MainActivity; false or absent rejects. */
public final class UpdateIdleState {
 /** Metadata only: foreground, screen on, no pending call or maintenance. Active video is not a reason to block a small HTTPS check. */
 public static boolean metadata(boolean ordinaryActivity,boolean foreground,boolean notFinishing,boolean screenOn,boolean noProfileSwitch,boolean noReset,boolean noMaintenance,boolean noDemoNotice){
  return ordinaryActivity&&foreground&&notFinishing&&screenOn&&noProfileSwitch&&noReset&&noMaintenance&&noDemoNotice;
 }
 public static boolean allowed(boolean ordinaryActivity,boolean foreground,boolean notFinishing,boolean screenOn,
 boolean noProfileSwitch,boolean noReset,boolean ownOrNoMaintenance,boolean noGridHandoff,boolean noDemoNotice,
 boolean noActiveLease,boolean noUnresolvedGuard,boolean noCatalogueWork,boolean noPreviewWork,
 boolean noMultiGrid,boolean noPoolWork,boolean noDirectWork){
 return ordinaryActivity&&foreground&&notFinishing&&screenOn&&noProfileSwitch&&noReset&&ownOrNoMaintenance&&noGridHandoff&&noDemoNotice&&noActiveLease&&noUnresolvedGuard&&noCatalogueWork&&noPreviewWork&&noMultiGrid&&noPoolWork&&noDirectWork;
 }
}
