package fr.kalan.mobile;

import android.content.*;
import android.content.pm.*;
import android.net.VpnService;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

final class VpnOptions {
    static SharedPreferences prefs(Context c) {return c.getSharedPreferences("vpn", Context.MODE_PRIVATE);}
    static int count(Context c){return prefs(c).getStringSet("packages",Collections.emptySet()).size();}
    static JSONArray apps(Context c) throws JSONException {
        PackageManager pm=c.getPackageManager();
        List<ApplicationInfo> apps=pm.getInstalledApplications(0);
        apps.sort(new ApplicationInfo.DisplayNameComparator(pm));
        Set<String> selected=prefs(c).getStringSet("packages",Collections.emptySet());
        Set<String> browsers = new HashSet<>();
        Intent web = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.invalid/"))
            .addCategory(Intent.CATEGORY_BROWSABLE);
        for (ResolveInfo handler : pm.queryIntentActivities(web, PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER))
            if (handler.filter != null && handler.filter.countDataAuthorities() == 0 && handler.activityInfo != null) browsers.add(handler.activityInfo.packageName);
        JSONArray out=new JSONArray();
        for(ApplicationInfo app:apps){
            if(!app.enabled || app.packageName.equals(c.getPackageName())) continue;
            out.put(new JSONObject().put("id",app.packageName).put("name",app.loadLabel(pm).toString())
                .put("browser",browsers.contains(app.packageName)).put("system",(app.flags & ApplicationInfo.FLAG_SYSTEM)!=0).put("selected",selected.contains(app.packageName)));
        }
        return out;
    }

    static void route(Context c,VpnService.Builder vpn) throws Exception {
        if(!prefs(c).getBoolean("selectedOnly",false)){vpn.addDisallowedApplication(c.getPackageName());return;}
        int installed=0;
        for(String pkg:prefs(c).getStringSet("packages",Collections.emptySet())){
            if(pkg.equals(c.getPackageName()))continue;
            try{vpn.addAllowedApplication(pkg);installed++;}catch(PackageManager.NameNotFoundException ignored){}
        }
        if(installed==0)throw new IOException("Aucune application sélectionnée disponible");
    }

    static void transport(Context c,List<String> command) throws Exception {
        SharedPreferences p=prefs(c);
        JSONObject settings=new JSONObject(Core.bridges(p.getString("bridge","direct"),p.getString("custom","")));
        JSONArray lines=settings.getJSONArray("lines");
        if(lines.length()==0)return;
        String path=new File(c.getApplicationInfo().nativeLibraryDir,"liblyrebird.so").getAbsolutePath();
        Collections.addAll(command,"--UseBridges","1","--ClientTransportPlugin","obfs4,snowflake,webtunnel exec "+path);
        for(int i=0;i<lines.length();i++){command.add("--Bridge");command.add(lines.getString(i));}
    }

    static String control(Context c,boolean renew,String onlyToken) throws IOException {
        File dir=c.getDir("tor",Context.MODE_PRIVATE);
        byte[] key=Files.readAllBytes(new File(dir,"control_auth_cookie").toPath());
        if(key.length!=32)throw new IOException("Cookie de contrôle indisponible");
        StringBuilder hex=new StringBuilder();
        for(byte b:key)hex.append(String.format(Locale.ROOT,"%02x",b&255));
        try(LocalSocket socket=new LocalSocket()){
            socket.connect(new LocalSocketAddress(new File(dir,"control").toString(),LocalSocketAddress.Namespace.FILESYSTEM));
            socket.setSoTimeout(4000);
            BufferedReader r=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
            Writer w=new OutputStreamWriter(socket.getOutputStream(),StandardCharsets.US_ASCII);
            w.write("AUTHENTICATE "+hex+"\r\n");w.flush();
            if(!"250 OK".equals(r.readLine()))throw new IOException("Authentification du contrôleur impossible");
            w.write(renew?"SIGNAL NEWNYM\r\n":"GETINFO traffic/read traffic/written circuit-status\r\n");w.flush();
            if(renew)return "250 OK".equals(r.readLine())?"Nouveaux circuits demandés pour les prochaines connexions.":"Demande de circuit refusée.";
            ArrayList<String> paths=new ArrayList<>();
            StringBuilder traffic=new StringBuilder();
            boolean inCircuitList = false;
            for(int i=0;i<400;i++){
                String line=r.readLine();
                if (line == null) break;
                if (line.equals("250+circuit-status=")) { inCircuitList = true; continue; }
                if (inCircuitList && line.equals(".")) { inCircuitList = false; continue; }
                if (!inCircuitList && (line.equals("250 OK") || line.matches("5[0-9]{2}[- +].*"))) break;
                if(line.matches("250[- ]traffic/(read|written)=[0-9]+")){
                    String label=line.contains("/read=")?"Reçus":"Envoyés";
                    traffic.append(label).append(" : ").append(line.substring(line.indexOf('=')+1)).append(" octets\n");
                    continue;
                }
                if (!inCircuitList) continue;
                String[] fields=line.split(" ");
                if(onlyToken!=null && !line.contains("SOCKS_USERNAME=\""+onlyToken+"\"") && !Arrays.asList(fields).contains("SOCKS_USERNAME="+onlyToken))continue;
                if(fields.length<3||!fields[1].equals("BUILT")||!fields[2].startsWith("$"))continue;
                ArrayList<String> names=new ArrayList<>();
                for(String hop:fields[2].split(",")){String[] n=hop.split("[~=]",2);names.add(n.length==2?n[1]:n[0].substring(1,Math.min(9,n[0].length())));}
                if(names.size()>=3)paths.add(String.join(" → ",names));
                if(paths.size()==8)break;
            }
            return (onlyToken==null?traffic.toString():"")+(paths.isEmpty()?"Aucun circuit complet observé.":String.join("\n",paths));
        }
    }
}
