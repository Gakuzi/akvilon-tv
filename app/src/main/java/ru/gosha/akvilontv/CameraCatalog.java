package ru.gosha.akvilontv;
/** Synthetic catalogue only. A real catalogue must be obtained through an authorized provider flow. */
final class CameraCatalog {
    static final String HALL="99:900000";
    private static final String[][] ROWS={{HALL,"Демо · Камера 1"},{"99:900010","Демо · Камера 2"},{"99:900011","Демо · Камера 3"},{"99:900012","Демо · Камера 4"}};
    static boolean contains(String id){return name(id)!=null;}
    static String name(String id){for(String[] row:ROWS)if(row[0].equals(id))return row[1];return null;}
    static String[][] rows(){String[][] copy=new String[ROWS.length][2];for(int i=0;i<ROWS.length;i++)copy[i]=ROWS[i].clone();return copy;}
}
