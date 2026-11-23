package fr.kalan.mobile;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** User-added Android quick setting. Connection setup stays in the normal consent flow. */
public final class TorTile extends TileService {
    private final android.content.BroadcastReceiver changes=new android.content.BroadcastReceiver(){
        @Override public void onReceive(android.content.Context c,Intent intent){updateTile();}
    };
    @Override public void onStartListening() {
        super.onStartListening();
        android.content.IntentFilter filter=new android.content.IntentFilter(Session.CHANGE);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(changes,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes,filter);
        updateTile();
    }
    @Override public void onStopListening(){unregisterReceiver(changes);super.onStopListening();}
    private void updateTile(){
        Tile tile=getQsTile();
        if(tile==null)return;
        tile.setState(Session.vpn?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        tile.setSubtitle(Session.network);
        tile.updateTile();
    }
    @Override public void onClick(){
        super.onClick();
        if(Session.vpn){
            startService(new Intent(this,TorTunnel.class).setAction(Session.STOP));
        }else{
            Intent open=new Intent(this,Dashboard.class).setAction("fr.kalan.mobile.OPEN_VPN")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
            if(Build.VERSION.SDK_INT>=34)startActivityAndCollapse(PendingIntent.getActivity(this,30,open,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT));
            else startActivityAndCollapse(open);
        }
    }
}
